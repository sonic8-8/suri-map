package com.surimap.core.offline

import com.surimap.core.network.AccessTokenProvider
import com.surimap.core.network.NoAccessTokenProvider
import com.surimap.core.network.SuriMapApiClient
import com.surimap.core.network.SuriMapApiRequest
import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.network.sharedOkHttpClient
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import org.json.JSONObject

data class OfflinePackageManifestQuery(
    val incidentId: String,
    val policePhoneId: String? = null,
    val knownManifestRevision: Long? = null
)

class OfflinePackageRepository(
    private val apiClient: SuriMapApiClient = SuriMapApiClient(),
    private val accessTokenProvider: AccessTokenProvider = NoAccessTokenProvider
) {
    suspend fun manifest(query: OfflinePackageManifestQuery): SuriMapApiResponse =
        manifest(query, accessTokenProvider.accessToken())

    suspend fun manifest(query: OfflinePackageManifestQuery, accessToken: String?): SuriMapApiResponse =
        apiClient.execute(
            SuriMapApiRequest(
                method = "GET",
                path = manifestPath(query),
                accessToken = accessToken,
                policePhoneId = query.policePhoneId
            )
        )

    private fun manifestPath(query: OfflinePackageManifestQuery): String {
        val queryPairs = listOfNotNull(
            query.policePhoneId?.let { "policePhoneId" to it },
            query.knownManifestRevision?.let { "knownManifestRevision" to it.toString() }
        )
        val queryString = queryPairs
            .takeIf(List<Pair<String, String>>::isNotEmpty)
            ?.joinToString("&") { (key, value) -> "${encodeQueryValue(key)}=${encodeQueryValue(value)}" }
            ?.let { "?$it" }
            .orEmpty()
        return "/api/incidents/${encodePathSegment(query.incidentId)}/offline-package/manifest$queryString"
    }
}

/** 서버에서는 타일을 하나씩 조회해 manifest를 만든다. 그래서 OkHttp 기본 읽기 제한(10초)보다 오래 기다린다. */
fun slowManifestApiClient(baseUrl: String): SuriMapApiClient = SuriMapApiClient(
    baseUrl = baseUrl,
    callFactory = sharedOkHttpClient.newBuilder().readTimeout(2, TimeUnit.MINUTES).build()
)

/** 서버 오류 때문에 서버의 manifest 버전을 확인하지 못한 응답이다. */
fun SuriMapApiResponse.couldNotCheckManifest(): Boolean = statusCode >= 500 || statusCode in setOf(408, 429)

/** 서버에 받을 manifest 버전이 없다는 응답이다. */
fun SuriMapApiResponse.hasNoManifestToDownload(): Boolean =
    errorCode == "package_manifest_not_ready" || errorCode == "overall_search_area_required"

fun SuriMapApiResponse.manifestVersionOrNull(): Int? {
    val json = body?.takeIf { isSuccessful && it.isNotBlank() } ?: return null
    return runCatching { JSONObject(json).getInt("manifestVersion") }.getOrNull()
}

private fun encodePathSegment(value: String): String = encodeQueryValue(value).replace("+", "%20")

private fun encodeQueryValue(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.toString())
