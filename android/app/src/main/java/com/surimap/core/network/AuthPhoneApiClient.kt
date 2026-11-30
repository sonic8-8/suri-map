package com.surimap.core.network

import com.surimap.core.sync.jsonObject
import com.surimap.core.sync.jsonString

data class RegisterFcmTokenNetworkRequest(
    val policePhoneId: String,
    val appInstanceId: String,
    val token: String
)

data class PolicePhoneHeartbeatNetworkRequest(
    val policePhoneId: String,
    val clientTs: String,
    val lastSyncAt: String? = null
)

class AuthPhoneApiClient(
    private val apiClient: SuriMapApiClient = SuriMapApiClient(),
    private val accessTokenProvider: AccessTokenProvider = NoAccessTokenProvider
) {
    suspend fun registerFcmToken(request: RegisterFcmTokenNetworkRequest): SuriMapApiResponse {
        return apiClient.execute(
            SuriMapApiRequest(
                method = "POST",
                path = "/api/fcm/tokens",
                body = jsonObject(
                    "appInstanceId" to jsonString(request.appInstanceId),
                    "token" to jsonString(request.token)
                ),
                accessToken = accessTokenProvider.accessToken(),
                policePhoneId = request.policePhoneId
            )
        )
    }

    // 이 요청에는 호출한 곳에서 넘긴 로그아웃하는 사람의 access token이 실린다. 그 사이에 다음 사람이 로그인했어도 그 사람의 토큰은 실리지 않는다.
    suspend fun revokeFcmToken(policePhoneId: String, accessToken: String?): SuriMapApiResponse {
        return apiClient.execute(
            SuriMapApiRequest(
                method = "DELETE",
                path = "/api/fcm/tokens",
                accessToken = accessToken,
                policePhoneId = policePhoneId
            )
        )
    }

    suspend fun heartbeat(request: PolicePhoneHeartbeatNetworkRequest): SuriMapApiResponse {
        return apiClient.execute(
            SuriMapApiRequest(
                method = "POST",
                path = "/api/sync/heartbeat",
                body = jsonObject(
                    "clientTs" to jsonString(request.clientTs),
                    "lastSyncAt" to request.lastSyncAt?.let(::jsonString)
                ),
                accessToken = accessTokenProvider.accessToken(),
                policePhoneId = request.policePhoneId
            )
        )
    }
}
