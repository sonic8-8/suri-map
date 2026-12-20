package com.surimap.core.map

import android.content.Context
import android.util.Log
import com.surimap.BuildConfig
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.reflect.KClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.maplibre.android.module.http.HttpRequestUtil

private const val MAP_LIBRE_TILE_LOG_TAG = "SuriMapTiles"
private const val MAP_REQUESTS_PER_HOST = 20

// 타일, 스타일, 글꼴 요청은 모두 같은 서버로 보내진다. OkHttp 기본값(호스트당 5개)으로 두면 글꼴 요청이 타일 요청 뒤에 밀린다.
private fun mapRequestDispatcher(): Dispatcher = Dispatcher().apply { maxRequestsPerHost = MAP_REQUESTS_PER_HOST }

// 지도 요청과 API 요청을 같은 연결 풀로 보내면 수색 차수를 바꿀 때 두 요청이 모두 늦어질 수 있어 지도 요청용 연결 풀을 따로 둔다.
// 스타일이 바뀔 때마다 MapLibreTileCallFactory를 새로 만들므로, 지도 연결을 다시 쓰도록 클라이언트는 하나만 둔다.
private val mapOkHttpClient: OkHttpClient = OkHttpClient.Builder()
    .dispatcher(mapRequestDispatcher())
    .build()

class MapLibreTileCallFactory(
    internal val delegate: Call.Factory = mapOkHttpClient,
    tileBaseUrl: String = BuildConfig.SURI_MAP_API_BASE_URL,
    private val accessTokenProvider: () -> String? = { null },
    private val policePhoneIdProvider: () -> String? = { null },
    private val offlineTileCache: OfflineTileCache? = null
) : Call.Factory {
    private val normalizedTileBaseUrl = tileBaseUrl.trimEnd('/').removeSuffix("/api")

    override fun newCall(request: Request): Call {
        val tileRequest = request.withTileHeadersIfNeeded()
        offlineTileCache
            ?.readTile(tileRequest.url)
            ?.let { bytes ->
                return CachedMapTileCall(tileRequest, bytes)
            }
        if (BuildConfig.DEBUG && tileRequest.url.toString().startsWith("$normalizedTileBaseUrl/tiles/")) {
            logTileRequest(tileRequest)
        }
        return delegate.newCall(tileRequest)
    }

    private fun Request.withTileHeadersIfNeeded(): Request {
        if (!url.toString().startsWith("$normalizedTileBaseUrl/tiles/")) {
            return this
        }

        val builder = newBuilder()
            .header("X-Client-Channel", "APP")

        accessTokenProvider()
            ?.takeIf(String::isNotBlank)
            ?.let { token ->
                builder.header("Authorization", if (token.startsWith("Bearer ")) token else "Bearer $token")
            }
        policePhoneIdProvider()
            ?.takeIf(String::isNotBlank)
            ?.let { builder.header("X-PolicePhone-Id", it) }

        return builder.build()
    }
}

class OfflineTileCache(private val rootDir: File) {
    suspend fun writeTile(itemKey: String, bytes: ByteArray) {
        writeTile(itemKey = itemKey, downloadUrl = null, bytes = bytes)
    }

    suspend fun writeTile(itemKey: String, downloadUrl: String?, bytes: ByteArray) {
        val tileFile = tileFileForItemKey(itemKey)
            ?: downloadUrl?.let(::tileFileForDownloadUrl)
            ?: return
        withContext(Dispatchers.IO) {
            tileFile.parentFile?.mkdirs()
            // 새 버전을 받는 동안에도 지도를 그릴 때 이 파일을 읽으므로, 다 쓴 뒤에 이름을 바꿔 교체한다.
            val tempFile = File.createTempFile("tile", ".tmp", tileFile.parentFile)
            try {
                tempFile.writeBytes(bytes)
                if (!tempFile.renameTo(tileFile)) {
                    throw IOException("tile_write_failed")
                }
            } finally {
                tempFile.delete()
            }
        }
    }

    fun readTile(url: HttpUrl): ByteArray? {
        val itemKey = url.toTileItemKey() ?: return null
        val tileFile = tileFileForItemKey(itemKey) ?: return null
        return runCatching {
            if (tileFile.isFile) {
                tileFile.readBytes()
            } else {
                null
            }
        }.getOrNull()
    }

    private fun tileFileForItemKey(itemKey: String): File? {
        val parts = itemKey.split(":")
        if (parts.size != 5 || parts[0] != "tile") {
            return null
        }
        val (_, style, z, x, y) = parts
        if (listOf(style, z, x, y).any { it.isBlank() || it.contains("..") || it.contains('/') }) {
            return null
        }
        return File(rootDir, "$style/$z/$x/$y.pbf")
    }

    private fun tileFileForDownloadUrl(downloadUrl: String): File? {
        val path =
            when {
                downloadUrl.startsWith("http://") || downloadUrl.startsWith("https://") ->
                    downloadUrl.toHttpUrlOrNull()?.encodedPath
                downloadUrl.startsWith("/") -> downloadUrl.substringBefore("?")
                else -> "/${downloadUrl.substringBefore("?")}"
            } ?: return null
        val segments = path.trim('/').split("/")
        if (segments.size != 5 || segments[0] != "tiles") {
            return null
        }
        val style = segments[1]
        val z = segments[2]
        val x = segments[3]
        val y = segments[4].removeSuffix(".pbf")
        return tileFileForItemKey("tile:$style:$z:$x:$y")
    }

    private fun HttpUrl.toTileItemKey(): String? {
        val segments = encodedPathSegments
        if (segments.size != 5 || segments[0] != "tiles") {
            return null
        }
        val style = segments[1]
        val z = segments[2]
        val x = segments[3]
        val y = segments[4].removeSuffix(".pbf")
        if (listOf(style, z, x, y).any(String::isBlank)) {
            return null
        }
        return "tile:$style:$z:$x:$y"
    }

    companion object {
        fun fromContext(context: Context): OfflineTileCache =
            OfflineTileCache(File(context.filesDir, "offline-map-tiles"))
    }
}

private class CachedMapTileCall(private val request: Request, private val bytes: ByteArray) : Call {
    private val executed = AtomicBoolean(false)
    private val canceled = AtomicBoolean(false)

    override fun request(): Request = request

    override fun execute(): Response {
        check(executed.compareAndSet(false, true)) { "Already Executed" }
        if (canceled.get()) {
            throw IOException("Canceled")
        }
        return response()
    }

    override fun enqueue(responseCallback: Callback) {
        try {
            responseCallback.onResponse(this, execute())
        } catch (exception: IOException) {
            responseCallback.onFailure(this, exception)
        }
    }

    override fun cancel() {
        canceled.set(true)
    }

    override fun isExecuted(): Boolean = executed.get()

    override fun isCanceled(): Boolean = canceled.get()

    override fun timeout(): Timeout = Timeout.NONE

    override fun <T : Any> tag(type: KClass<T>): T? = null

    override fun <T> tag(type: Class<out T>): T? = null

    override fun <T : Any> tag(type: KClass<T>, computeIfAbsent: () -> T): T = computeIfAbsent()

    override fun <T : Any> tag(type: Class<T>, computeIfAbsent: () -> T): T = computeIfAbsent()

    override fun clone(): Call = CachedMapTileCall(request, bytes)

    private fun response(): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .header("X-SuriMap-Offline-Cache", "HIT")
        .body(bytes.toResponseBody("application/x-protobuf".toMediaType()))
        .build()
}

object MapLibreTileHttpInstaller {
    fun install(callFactory: Call.Factory) {
        if (BuildConfig.DEBUG) {
            HttpRequestUtil.setLogEnabled(true)
            HttpRequestUtil.setPrintRequestUrlOnFailure(true)
        }
        HttpRequestUtil.setOkHttpClient(callFactory)
    }
}

private fun logTileRequest(request: Request) {
    runCatching {
        Log.d(MAP_LIBRE_TILE_LOG_TAG, "MapLibre request ${request.method} ${request.url.encodedPath}")
    }
}
