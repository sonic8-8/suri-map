package com.surimap.core.auth

import android.content.ActivityNotFoundException
import androidx.activity.result.ActivityResult
import com.surimap.feature.bootstrap.data.AndroidOidcLoginClient
import com.surimap.feature.bootstrap.data.OidcSessionRefreshResult
import kotlinx.coroutines.Job

// Keycloak 로그아웃 화면에 넘길 값이다. idTokenHint가 null이어도 로그아웃 화면은 열린다.
data class KeycloakLogoutRequest(val idTokenHint: String?)

// 로그아웃 절차다. 사건 선택 화면의 로그아웃 버튼과 접속 확인 화면의 "다른 계정으로 로그인" 버튼에서 같은 절차가 실행된다.
// 이 절차가 끝나면 화면의 로그인 상태가 지워진다. 그다음 Keycloak 로그아웃 화면이 열린다.
class AccountLogout(
    private val screenSessions: OidcSessionStateStore,
    private val accountSessions: AccountSessionLifecycle,
    private val keycloak: KeycloakTokenClient,
    private val startFcmCleanup: (logoutAccessToken: suspend () -> String?) -> Job
) {
    // FCM 정리가 시작된 뒤 offline token이 처리된다. 그다음 화면 세션이 지워진다. 화면 로그아웃은 FCM 정리가 끝나기 전에 진행된다.
    fun logOut(): KeycloakLogoutRequest {
        // 로그아웃하는 사람의 인증 상태는 화면 세션을 지우기 전에 따로 보관된다. 그래서 정리하는 동안 다음 사람이 로그인해도 그 사람의 토큰은 쓰이지 않는다.
        val loggingOut = screenSessions.load()
        val fcmCleanup = startFcmCleanup { loggingOut?.let { freshAccessToken(it) } }
        accountSessions.switchAccount(fcmCleanup = fcmCleanup)
        return KeycloakLogoutRequest(
            idTokenHint = loggingOut?.let(AndroidOidcLoginClient::sessionFromAuthStateJson)?.idToken
        )
    }

    // 화면 세션의 access token은 통신이 끊긴 동안 만료됐을 수 있다. 그래서 연결 해제 요청에는 로그아웃하는 사람의 offline token으로 갱신한 access token이 쓰인다.
    // 갱신하지 못하면 화면 세션에 있던 access token이 그대로 쓰인다. 이 토큰이 만료됐으면 연결 해제 요청은 거절된다. 이때도 앱의 FCM 정리는 끝난다.
    // 갱신한 결과는 저장되지 않는다. realm 설정(revokeRefreshToken=false)에서는 갱신해도 offline token이 바뀌지 않기 때문이다.
    private suspend fun freshAccessToken(authStateJson: String): String? {
        val accountId = authStateAccountId(authStateJson)
        val refreshed = keycloak.refresh(authStateJson) as? OidcSessionRefreshResult.Refreshed
        return refreshed?.session?.accessToken?.takeIf {
            authStateAccountId(refreshed.session.authStateJson) ==
                accountId
        }
            ?: AndroidOidcLoginClient.sessionFromAuthStateJson(authStateJson)?.accessToken
    }
}

// Keycloak 로그아웃 화면이 열리지 않으면 바로 새 로그인 화면이 열린다.
fun openKeycloakLogout(launch: () -> Unit, openLogin: () -> Unit) {
    try {
        launch()
    } catch (_: ActivityNotFoundException) {
        openLogin()
    }
}

// Keycloak 로그아웃 화면이 취소되거나 실패해도 새 로그인 화면이 열린다. 화면 세션은 그 전에 이미 지워졌기 때문이다.
fun keycloakLogoutClosed(openLogin: () -> Unit): (ActivityResult) -> Unit = { openLogin() }
