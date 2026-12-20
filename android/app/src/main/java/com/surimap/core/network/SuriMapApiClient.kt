package com.surimap.core.network

import com.surimap.BuildConfig
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
private val ERROR_FIELD = Regex(""""error"\s*:\s*"([^"]+)"""")

data class SuriMapApiRequest(
    val method: String,
    val path: String,
    val body: String? = null,
    val accessToken: String? = null,
    val policePhoneId: String? = null,
    val idempotencyKey: String? = null
)

data class SuriMapApiResponse(
    val statusCode: Int,
    val body: String?,
    val errorCode: String?,
    val retryAfterDelayMs: Long? = null,
    val requestStartedAtMillis: Long? = null,
    val responseReceivedAtMillis: Long? = null
) {
    val isSuccessful: Boolean = statusCode in 200..299
}

class SuriMapNetworkException(cause: Throwable) : IOException("network_error", cause)

fun interface AccessTokenProvider {
    fun accessToken(): String?
}

object NoAccessTokenProvider : AccessTokenProvider {
    override fun accessToken(): String? = null
}

/** 요청마다 연결을 다시 맺지 않도록 앱의 서버 요청에는 이 클라이언트의 연결 풀이 같이 쓰인다. 설정이 다른 클라이언트는 newBuilder()로 만든다. */
val sharedOkHttpClient: OkHttpClient = OkHttpClient()

class SuriMapApiClient(
    private val baseUrl: String = BuildConfig.SURI_MAP_API_BASE_URL,
    internal val callFactory: Call.Factory = sharedOkHttpClient,
    private val nowMillis: () -> Long = System::currentTimeMillis
) {
    suspend fun execute(request: SuriMapApiRequest): SuriMapApiResponse = withContext(Dispatchers.IO) {
        try {
            val call = callFactory.newCall(toOkHttpRequest(request))
            val requestStartedAtMillis = nowMillis()
            val response = call.execute()
            val responseReceivedAtMillis = nowMillis()
            response.use {
                val body = it.body.string()
                SuriMapApiResponse(
                    statusCode = it.code,
                    body = body.ifBlank { null },
                    errorCode = parseErrorCode(body),
                    retryAfterDelayMs = parseRetryAfterDelayMs(it.header("Retry-After")),
                    requestStartedAtMillis = requestStartedAtMillis,
                    responseReceivedAtMillis = responseReceivedAtMillis
                )
            }
        } catch (exception: IOException) {
            throw SuriMapNetworkException(exception)
        }
    }

    private fun toOkHttpRequest(request: SuriMapApiRequest): Request {
        val builder = Request.Builder()
            .url(buildUrl(request.path))
            .header("X-Client-Channel", "APP")

        request.accessToken
            ?.takeIf(String::isNotBlank)
            ?.let { token ->
                builder.header(
                    "Authorization",
                    if (token.startsWith("Bearer ")) token else "Bearer $token"
                )
            }
        request.policePhoneId
            ?.takeIf(String::isNotBlank)
            ?.let { builder.header("X-PolicePhone-Id", it) }
        request.idempotencyKey
            ?.takeIf(String::isNotBlank)
            ?.let { builder.header("Idempotency-Key", it) }

        val body = request.body?.toRequestBody(JSON_MEDIA_TYPE)
        return builder.method(request.method.uppercase(), body).build()
    }

    private fun buildUrl(path: String): String {
        val normalizedBaseUrl = baseUrl.trimEnd('/')
        val normalizedPath = if (path.startsWith("/")) path else "/$path"
        if (normalizedBaseUrl.endsWith("/api") && normalizedPath.startsWith("/api/")) {
            return normalizedBaseUrl + normalizedPath.removePrefix("/api")
        }
        return normalizedBaseUrl + normalizedPath
    }
}

private fun parseErrorCode(body: String): String? {
    if (body.isBlank()) {
        return null
    }
    return ERROR_FIELD.find(body)?.groupValues?.get(1)
}

private fun parseRetryAfterDelayMs(value: String?): Long? {
    val seconds = value?.trim()?.toLongOrNull() ?: return null
    return (seconds * 1_000L).takeIf { it >= 0L }
}
