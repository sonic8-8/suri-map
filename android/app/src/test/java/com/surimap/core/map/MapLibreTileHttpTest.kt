package com.surimap.core.map

import com.surimap.core.network.sharedOkHttpClient
import com.surimap.testing.policePhoneIdFixture
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.reflect.KClass
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class MapLibreTileHttpTest {

    @Test
    fun mapRequestsUseConnectionsSeparateFromApiAndAreNotLimitedToFivePerHost() {
        val delegate = MapLibreTileCallFactory().delegate as OkHttpClient

        assertNotSame(sharedOkHttpClient.connectionPool, delegate.connectionPool)
        assertEquals(20, delegate.dispatcher.maxRequestsPerHost)
    }

    @Test
    fun mapRequestsKeepConnectionsWhenTileCallFactoryIsRecreated() {
        val first = MapLibreTileCallFactory().delegate as OkHttpClient
        val second = MapLibreTileCallFactory().delegate as OkHttpClient

        assertSame(first.connectionPool, second.connectionPool)
    }

    @Test
    fun mapLibreTileRequestFactoryAddsAppHeadersOnlyForTilesRoutes() {
        val delegate = CapturingCallFactory()
        val factory = MapLibreTileCallFactory(
            delegate = delegate,
            tileBaseUrl = "https://suri-map.example.com/api",
            accessTokenProvider = { "access-token-1" },
            policePhoneIdProvider = { POLICE_PHONE_ID }
        )

        factory.newCall(
            Request.Builder()
                .url("https://suri-map.example.com/tiles/styles/osm-local.json")
                .build()
        )

        val request = delegate.lastRequest!!
        assertEquals("APP", request.header("X-Client-Channel"))
        assertEquals("Bearer access-token-1", request.header("Authorization"))
        assertEquals(POLICE_PHONE_ID, request.header("X-PolicePhone-Id"))
        assertNull(request.header("Idempotency-Key"))
    }

    @Test
    fun mapLibreTileRequestFactoryAddsAppHeadersForGlyphRoutes() {
        val delegate = CapturingCallFactory()
        val factory = MapLibreTileCallFactory(
            delegate = delegate,
            tileBaseUrl = "https://suri-map.example.com/api",
            accessTokenProvider = { "access-token-1" },
            policePhoneIdProvider = { POLICE_PHONE_ID }
        )

        factory.newCall(
            Request.Builder()
                .url("https://suri-map.example.com/tiles/fonts/Pretendard%20GOV/0-255.pbf")
                .build()
        )

        val request = delegate.lastRequest!!
        assertEquals("APP", request.header("X-Client-Channel"))
        assertEquals("Bearer access-token-1", request.header("Authorization"))
        assertEquals(POLICE_PHONE_ID, request.header("X-PolicePhone-Id"))
    }

    @Test
    fun mapLibreTileRequestFactoryLeavesExternalResourcesUnchanged() {
        val delegate = CapturingCallFactory()
        val factory = MapLibreTileCallFactory(
            delegate = delegate,
            tileBaseUrl = "https://suri-map.example.com/api",
            accessTokenProvider = { "access-token-1" },
            policePhoneIdProvider = { POLICE_PHONE_ID }
        )

        factory.newCall(
            Request.Builder()
                .url("https://external-tiles.example.com/tiles/osm-local/15/27935/12960.pbf")
                .build()
        )

        val request = delegate.lastRequest!!
        assertNull(request.header("X-Client-Channel"))
        assertNull(request.header("Authorization"))
        assertNull(request.header("X-PolicePhone-Id"))
    }

    @Test
    fun mapLibreTileRequestFactoryServesDownloadedTileCacheBeforeNetwork() = runBlocking {
        val tileBytes = byteArrayOf(0x0A, 0x02, 0x01)
        val cacheDir = createTempDirectory(prefix = "suri-map-offline-tiles").toFile()
        val cache = OfflineTileCache(cacheDir)
        cache.writeTile("tile:osm-local:15:27935:12960", tileBytes)
        val delegate = CapturingCallFactory()
        val factory = MapLibreTileCallFactory(
            delegate = delegate,
            tileBaseUrl = "https://suri-map.example.com/api",
            accessTokenProvider = { "access-token-1" },
            policePhoneIdProvider = { POLICE_PHONE_ID },
            offlineTileCache = cache
        )

        try {
            val response =
                factory.newCall(
                    Request.Builder()
                        .url("https://suri-map.example.com/tiles/osm-local/15/27935/12960.pbf")
                        .build()
                ).execute()

            assertArrayEquals(tileBytes, response.body.bytes())
            assertEquals("HIT", response.header("X-SuriMap-Offline-Cache"))
            assertNull(delegate.lastRequest)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun mapLibreTileRequestFactoryServesDownloadedStyleJson() = runBlocking {
        val styleBytes = """{"version":8,"sources":{},"layers":[]}""".encodeToByteArray()
        val cacheDir = createTempDirectory(prefix = "suri-map-offline-tiles").toFile()
        val cache = OfflineTileCache(cacheDir)
        cache.writeTile("style:osm-local", "/tiles/styles/osm-local.json", styleBytes)
        val delegate = CapturingCallFactory()

        try {
            val response =
                cachedFactory(delegate, cache).newCall(
                    Request.Builder().url("https://suri-map.example.com/tiles/styles/osm-local.json").build()
                ).execute()

            assertArrayEquals(styleBytes, response.body.bytes())
            assertEquals("application/json", response.body.contentType()?.toString())
            assertNull(delegate.lastRequest)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun mapLibreTileRequestFactoryServesDownloadedGlyphRange() = runBlocking {
        val glyphBytes = byteArrayOf(0x0A, 0x05)
        val cacheDir = createTempDirectory(prefix = "suri-map-offline-tiles").toFile()
        val cache = OfflineTileCache(cacheDir)
        cache.writeTile(
            "glyph:Pretendard GOV:44032-44287",
            "/tiles/fonts/Pretendard%20GOV/44032-44287.pbf",
            glyphBytes
        )
        val delegate = CapturingCallFactory()

        try {
            val response =
                cachedFactory(delegate, cache).newCall(
                    Request.Builder()
                        .url("https://suri-map.example.com/tiles/fonts/Pretendard%20GOV/44032-44287.pbf")
                        .build()
                ).execute()

            assertArrayEquals(glyphBytes, response.body.bytes())
            assertEquals("application/x-protobuf", response.body.contentType()?.toString())
            assertNull(delegate.lastRequest)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun offlineTileCacheIgnoresPathTraversal() = runBlocking {
        val cacheRoot = createTempDirectory(prefix = "suri-map-offline-root").toFile()
        val cacheDir = File(cacheRoot, "cache").apply { mkdirs() }
        val cache = OfflineTileCache(cacheDir)

        try {
            cache.writeTile("glyph:escape", "/tiles/fonts/..%2F..%2Fescape.pbf", byteArrayOf(0x01))
            cache.writeTile("glyph:dot-dot", "/tiles/../escape.pbf", byteArrayOf(0x01))

            assertEquals(listOf("cache"), cacheRoot.list()!!.toList())
            assertEquals(0, cacheDir.walk().count { it.isFile })
            assertNull(cache.readTile("https://suri-map.example.com/tiles/fonts/..%2Fcache.pbf".toHttpUrl()))
        } finally {
            cacheRoot.deleteRecursively()
        }
    }

    private fun cachedFactory(delegate: Call.Factory, cache: OfflineTileCache) = MapLibreTileCallFactory(
        delegate = delegate,
        tileBaseUrl = "https://suri-map.example.com/api",
        offlineTileCache = cache
    )

    private class CapturingCallFactory : Call.Factory {
        var lastRequest: Request? = null

        override fun newCall(request: Request): Call {
            lastRequest = request
            return CapturingCall(request)
        }
    }

    private class CapturingCall(private val request: Request) : Call {
        override fun request(): Request = request
        override fun execute(): Response = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("test")
            .body("{}".toResponseBody())
            .build()

        override fun enqueue(responseCallback: Callback) = error("async calls are not used")
        override fun cancel() = Unit
        override fun isExecuted(): Boolean = false
        override fun isCanceled(): Boolean = false
        override fun timeout(): Timeout = Timeout.NONE
        override fun <T : Any> tag(type: KClass<T>): T? = null
        override fun <T> tag(type: Class<out T>): T? = null
        override fun <T : Any> tag(type: KClass<T>, computeIfAbsent: () -> T): T = computeIfAbsent()
        override fun <T : Any> tag(type: Class<T>, computeIfAbsent: () -> T): T = computeIfAbsent()
        override fun clone(): Call = CapturingCall(request)
    }

    private companion object {
        val POLICE_PHONE_ID = policePhoneIdFixture("1")
    }
}
