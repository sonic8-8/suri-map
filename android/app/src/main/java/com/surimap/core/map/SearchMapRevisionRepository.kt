package com.surimap.core.map

import com.surimap.core.network.AccessTokenProvider
import com.surimap.core.network.NoAccessTokenProvider
import com.surimap.core.network.SuriMapApiClient
import com.surimap.core.network.SuriMapApiRequest
import com.surimap.core.network.SuriMapApiResponse
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import org.json.JSONException
import org.json.JSONObject

data class SearchMapRevisionQuery(
    val incidentId: String,
    val opId: String? = null,
    val policePhoneId: String? = null
)

// 업무폰에 저장한 수색 차수와 서버의 현재 수색 차수가 다르면 서버의 현재 수색 차수를 돌려준다.
// 둘 중 하나라도 알 수 없으면 null이다.
fun SuriMapApiResponse.changedCurrentOpIdOrNull(knownOpId: String?): String? {
    if (knownOpId.isNullOrBlank()) return null
    val json = body?.takeIf { isSuccessful && it.isNotBlank() } ?: return null
    val currentOpId =
        try {
            // JSON null을 optString으로 읽으면 문자열 "null"이 되므로 null인지 먼저 확인한다.
            JSONObject(json).takeUnless { it.isNull("currentOpId") }?.optString("currentOpId")?.takeIf(String::isNotBlank)
        } catch (_: JSONException) {
            null
        } ?: return null
    return currentOpId.takeIf { it != knownOpId }
}

class SearchMapRevisionRepository(
    private val apiClient: SuriMapApiClient = SuriMapApiClient(),
    private val accessTokenProvider: AccessTokenProvider = NoAccessTokenProvider
) {
    suspend fun revisions(query: SearchMapRevisionQuery): SuriMapApiResponse {
        return apiClient.execute(
            SuriMapApiRequest(
                method = "GET",
                path = mapRevisionPath(query),
                accessToken = accessTokenProvider.accessToken()
            )
        )
    }

    private fun mapRevisionPath(query: SearchMapRevisionQuery): String {
        val params = buildList {
            query.opId?.takeIf(String::isNotBlank)?.let { add("opId=${encodeQueryValue(it)}") }
            query.policePhoneId?.takeIf(String::isNotBlank)?.let {
                add("policePhoneId=${encodeQueryValue(it)}")
            }
        }
        val queryString =
            params.takeIf(List<String>::isNotEmpty)?.joinToString("&")?.let { "?$it" }.orEmpty()
        return "/api/incidents/${encodePathSegment(query.incidentId)}/map-revisions$queryString"
    }

    private fun encodePathSegment(value: String): String = encodeQueryValue(value).replace("+", "%20")

    private fun encodeQueryValue(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.toString())
    }
}
