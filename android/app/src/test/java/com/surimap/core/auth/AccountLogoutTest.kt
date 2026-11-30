package com.surimap.core.auth

import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.Looper
import androidx.activity.result.ActivityResult
import com.surimap.core.fcm.FcmRegistrationCoordinator
import com.surimap.core.fcm.FcmTokenProvider
import com.surimap.core.fcm.SharedPreferencesFcmRegistrationStateStore
import com.surimap.core.network.AuthPhoneApiClient
import com.surimap.core.network.SuriMapApiClient
import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.network.SuriMapNetworkException
import com.surimap.feature.bootstrap.data.AndroidOidcLoginClient
import com.surimap.feature.incidents.ui.AccountMenuState
import com.surimap.feature.incidents.ui.LogoutConfirmDialogText
import com.surimap.testing.AccountSessionHarness
import com.surimap.testing.AccountSessionHarness.Companion.ACCOUNT_A
import com.surimap.testing.AccountSessionHarness.Companion.ACCOUNT_B
import com.surimap.testing.AccountSessionHarness.Companion.INCIDENT_ID
import com.surimap.testing.AccountSessionHarness.Companion.POLICE_PHONE_ID
import com.surimap.testing.KeycloakCall
import com.surimap.testing.loggedInAuthStateJson
import com.surimap.ui.navigation.accountIdClaim
import java.io.IOException
import java.util.Collections
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// 사건 선택 화면의 계정 버튼에서 로그아웃할 때의 절차를 확인한다. "다른 계정으로 로그인" 버튼을 눌러도 같은 절차가 실행된다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccountLogoutTest {
    private val phone = AccountSessionHarness()
    private val steps = mutableListOf<String>()

    @After
    fun tearDown() {
        phone.close()
    }

    @Test
    fun confirmedLogoutMovesOfflineTokenAndClearsScreenSessionBeforeKeycloakLogoutThenOpensLogin() {
        phone.logIn(ACCOUNT_A)

        val request = logout().logOut()
        openKeycloakLogout(
            launch = {
                steps += "keycloakLogout"
                assertNotNull(phone.offlineTokens.load(ACCOUNT_A))
                assertNull(phone.screenSessions.load())
            },
            openLogin = { steps += "login" }
        )
        keycloakLogoutClosed(openLogin = { steps += "login" })(ActivityResult(Activity.RESULT_OK, null))

        assertNotNull(request)
        assertEquals(listOf("fcmCleanup", "keycloakLogout", "login"), steps)
    }

    @Test
    fun cancelledKeycloakLogoutStillOpensLogin() {
        phone.logIn(ACCOUNT_A)
        logout().logOut()

        keycloakLogoutClosed(openLogin = { steps += "login" })(ActivityResult(Activity.RESULT_CANCELED, null))

        assertEquals(listOf("fcmCleanup", "login"), steps)
    }

    @Test
    fun keycloakLogoutThatCannotOpenStillOpensLogin() {
        phone.logIn(ACCOUNT_A)
        logout().logOut()

        openKeycloakLogout(
            launch = { throw ActivityNotFoundException("no browser") },
            openLogin = { steps += "login" }
        )

        assertEquals(listOf("fcmCleanup", "login"), steps)
        assertNull(phone.screenSessions.load())
    }

    @Test
    fun cancellingConfirmDialogKeepsScreenSessionFcmAndOfflineTokens() {
        phone.logIn(ACCOUNT_A)
        val screenSession = phone.screenSessions.load()
        val menu = AccountMenuState(onLogout = { logout().logOut() })

        menu.openSheet()
        menu.requestLogout()
        menu.cancelLogout()

        assertFalse(menu.sheetOpen)
        assertFalse(menu.confirmOpen)
        assertEquals(emptyList<String>(), steps)
        assertEquals(screenSession, phone.screenSessions.load())
        assertEquals(emptySet<String>(), phone.offlineTokens.accountIds())
        assertEquals(0, phone.revocationScheduledCount)
    }

    @Test
    fun confirmingDialogLogsOut() {
        phone.logIn(ACCOUNT_A)
        val menu = AccountMenuState(onLogout = { logout().logOut() })

        menu.openSheet()
        menu.requestLogout()
        menu.confirmLogout()

        assertFalse(menu.confirmOpen)
        assertEquals(listOf("fcmCleanup"), steps)
        assertNull(phone.screenSessions.load())
    }

    @Test
    fun confirmDialogHasNoDutyShiftOrUnsentRecordNotice() {
        val text = LogoutConfirmDialogText.visibleText()

        assertEquals(listOf("로그아웃할까요?", "취소", "로그아웃"), text)
        assertTrue(text.none { it.contains("근무") || it.contains("미전송") })
    }

    @Test
    fun logoutDuringDutyShiftDoesNotRecordDutyShiftEnd() = runBlocking {
        phone.logIn(ACCOUNT_A)
        phone.recordDutyShiftStart(ACCOUNT_A, "duty-start-a")

        logout().logOut()

        val rows = phone.database.outboxDao().findByIncidentId(INCIDENT_ID)
        assertEquals(listOf("duty-start-a"), rows.map { it.idempotencyKey })
        assertTrue(rows.none { it.requestPath.startsWith("/api/duty-shifts/") })
    }

    @Test
    fun expiredAccessTokenLogoutRevokesFcmWithRefreshedTokenOfLoggingOutAccount() = runBlocking {
        phone.logIn(ACCOUNT_A)
        val expiredAccessToken = AndroidOidcLoginClient.sessionFromAuthStateJson(phone.screenSessions.load())!!.accessToken
        val fcm = FcmFixture()

        logout(startFcmCleanup = fcm.startCleanup(this)).logOut()
        fcm.cleanup.join()

        val revokedWith = fcm.revokedWith.single()
        assertEquals(ACCOUNT_A, revokedWith.accountIdClaim())
        assertNotEquals(expiredAccessToken, revokedWith)
        assertEquals(listOf("revoke", "deleteToken"), fcm.calls)
    }

    @Test
    fun nextAccountLoginDuringCleanupDoesNotLendItsTokenToRevoke() = runBlocking {
        phone.logIn(ACCOUNT_A)
        phone.keycloak.beforeRefreshResponse = {
            phone.keycloak.beforeRefreshResponse = null
            phone.logIn(ACCOUNT_B)
        }
        val fcm = FcmFixture()

        logout(startFcmCleanup = fcm.startCleanup(this)).logOut()
        fcm.cleanup.join()

        assertEquals(ACCOUNT_A, fcm.revokedWith.single().accountIdClaim())
        assertEquals(ACCOUNT_B, authStateAccountId(phone.screenSessions.load()!!))
    }

    @Test
    fun networkFailureStillFinishesAppFcmCleanupAndScreenLogout() = runBlocking {
        phone.logIn(ACCOUNT_A)
        phone.keycloak.networkDown = true
        val fcm = FcmFixture(revoke = { throw SuriMapNetworkException(IOException("offline")) })

        logout(startFcmCleanup = fcm.startCleanup(this)).logOut()
        openKeycloakLogout(launch = { steps += "keycloakLogout" }, openLogin = { steps += "login" })
        fcm.cleanup.join()

        assertEquals(listOf("revoke", "deleteToken"), fcm.calls)
        assertNull(fcm.stateStore.pendingToken())
        assertNull(phone.screenSessions.load())
        assertEquals(listOf("keycloakLogout"), steps)
    }

    @Test
    fun refreshBodyReadFailureStillCompletesFcmCleanupWithScreenSessionToken() = runBlocking {
        phone.logIn(ACCOUNT_A)
        val screenAccessToken = AndroidOidcLoginClient.sessionFromAuthStateJson(phone.screenSessions.load())!!.accessToken
        phone.keycloak.refreshBodyReadFails = true
        val fcm = FcmFixture()

        logout(startFcmCleanup = fcm.startCleanup(this)).logOut()
        fcm.cleanup.join()

        assertFalse(fcm.cleanup.isCancelled)
        assertEquals(listOf(screenAccessToken), fcm.revokedWith)
        assertEquals(listOf("revoke", "deleteToken"), fcm.calls)
        assertNull(fcm.stateStore.pendingToken())
    }

    @Test
    fun revocationAfterOutboxSendSkipsAccountWhoseFcmCleanupIsInProgress() = runBlocking {
        val offlineTokenA = phone.logIn(ACCOUNT_A)
        // FCM 정리의 갱신 요청이 Keycloak에 닿기 직전에, 다른 outbox 전송이 끝나 예약된 철회 작업이 먼저 실행된다.
        phone.keycloak.beforeRefreshResponse = {
            phone.keycloak.beforeRefreshResponse = null
            runBlocking {
                phone.flush()
                phone.revokeTokensWithoutUnsentRecords()
            }
        }
        val fcm = FcmFixture()

        logout(startFcmCleanup = fcm.startCleanup(this)).logOut()
        fcm.cleanup.join()

        assertEquals(emptyList<KeycloakCall>(), phone.keycloak.revokeCalls())
        assertTrue(phone.keycloak.isValid(offlineTokenA))
        assertEquals(ACCOUNT_A, fcm.revokedWith.single().accountIdClaim())
        assertEquals(1, phone.revocationScheduledCount)

        phone.revokeTokensWithoutUnsentRecords()

        assertEquals(1, phone.keycloak.revokeCalls().size)
        assertFalse(phone.keycloak.isValid(offlineTokenA))
    }

    @Test
    fun nextAccountRegistersOnlyAfterAppFcmCleanupOfLoggingOutAccount() = runBlocking {
        phone.logIn(ACCOUNT_A)
        val releaseRevoke = CompletableDeferred<Unit>()
        val fcm = FcmFixture(revoke = { releaseRevoke.await() })

        logout(startFcmCleanup = fcm.startCleanup(this)).logOut()
        phone.logIn(ACCOUNT_B)
        val registration = launch { fcm.coordinator().registerCurrentToken(ACCOUNT_B, POLICE_PHONE_ID) }
        yield()
        assertEquals(emptyList<String>(), fcm.calls.filter { it != "revoke" })

        releaseRevoke.complete(Unit)
        fcm.cleanup.join()
        registration.join()

        assertEquals(listOf("revoke", "deleteToken", "register"), fcm.calls)
    }

    @Test
    fun offlineTokenRevocationIsScheduledAfterFcmCleanupFinishes() = runBlocking {
        phone.logIn(ACCOUNT_A)
        val releaseRevoke = CompletableDeferred<Unit>()
        val fcm = FcmFixture(revoke = { releaseRevoke.await() })

        logout(startFcmCleanup = fcm.startCleanup(this)).logOut()
        yield()
        assertEquals(0, phone.revocationScheduledCount)

        releaseRevoke.complete(Unit)
        fcm.cleanup.join()

        assertEquals(1, phone.revocationScheduledCount)
    }

    @Test
    fun validAccessTokenLogoutSendsRevokeRequestOffMainThread() {
        phone.accountSessions.loggedIn(
            loggedInAuthStateJson(
                ACCOUNT_A,
                "offline-a",
                issuedAtEpochMs = phone.nowMillis,
                accessTokenExpiresAtEpochMs = phone.nowMillis + 7_200_000L
            )
        )

        assertEquals(listOf("revoke" to false), requestsSentOnMainThreadDuringLogout())
    }

    @Test
    fun expiredAccessTokenLogoutSendsRefreshAndRevokeRequestsOffMainThread() {
        phone.logIn(ACCOUNT_A)

        assertEquals(listOf("refresh" to false, "revoke" to false), requestsSentOnMainThreadDuringLogout())
    }

    // 사용자가 화면에서 로그아웃하는 것과 같이 main thread에서 로그아웃을 시작한다. FCM 정리의 범위도 앱과 같은 Dispatchers.IO다.
    // 반환값은 보낸 요청과 그 요청이 main thread에서 실행됐는지 여부다.
    private fun requestsSentOnMainThreadDuringLogout(): List<Pair<String, Boolean>> {
        assertTrue(Looper.getMainLooper().isCurrentThread)
        val requests = Collections.synchronizedList(mutableListOf<Pair<String, Boolean>>())
        phone.keycloak.beforeRefreshResponse = { requests += "refresh" to Looper.getMainLooper().isCurrentThread }
        val httpClient =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    requests += "revoke" to Looper.getMainLooper().isCurrentThread
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(204)
                        .message("fake")
                        .body("".toResponseBody())
                        .build()
                }
                .build()
        val api = AuthPhoneApiClient(SuriMapApiClient(baseUrl = "https://suri-map.internal", callFactory = httpClient))
        val fcm = FcmFixture(revoke = { api.revokeFcmToken(POLICE_PHONE_ID, null) })

        logout(startFcmCleanup = fcm.startCleanup(CoroutineScope(SupervisorJob() + Dispatchers.IO))).logOut()
        runBlocking { fcm.cleanup.join() }

        assertEquals(listOf("revoke", "deleteToken"), fcm.calls)
        return requests
    }

    // 실제 FCM 정리와 같은 coordinator로 연결 해제 요청에 실린 access token과 정리 순서를 기록하는 테스트 도구다.
    private class FcmFixture(private val revoke: suspend () -> Unit = {}) {
        val calls = mutableListOf<String>()
        val revokedWith = mutableListOf<String?>()
        val stateStore =
            SharedPreferencesFcmRegistrationStateStore(RuntimeEnvironment.getApplication(), "test_fcm_registration")
                .apply { savePendingToken("fcm-token-a") }
        lateinit var cleanup: Job

        fun startCleanup(scope: CoroutineScope): (suspend () -> String?) -> Job = { accessToken ->
            coordinator().startLogoutCleanup(scope, POLICE_PHONE_ID, accessToken).also { cleanup = it }
        }

        fun coordinator(): FcmRegistrationCoordinator =
            FcmRegistrationCoordinator(
                firebaseMessagingEnabled = true,
                tokenProvider =
                    object : FcmTokenProvider {
                        override suspend fun currentToken(): String = "fcm-token-a"

                        override suspend fun deleteToken() {
                            calls += "deleteToken"
                        }
                    },
                stateStore = stateStore,
                registerToken = {
                    calls += "register"
                    SuriMapApiResponse(statusCode = 200, body = null, errorCode = null)
                },
                revokeToken = { _, accessToken ->
                    calls += "revoke"
                    revokedWith += accessToken
                    revoke()
                    SuriMapApiResponse(statusCode = 204, body = null, errorCode = null)
                }
            )
    }

    private fun logout(startFcmCleanup: (suspend () -> String?) -> Job = { _ ->
        steps += "fcmCleanup"
        Job().apply { complete() }
    }): AccountLogout =
        AccountLogout(
            screenSessions = phone.screenSessions,
            accountSessions = phone.accountSessions,
            keycloak = phone.keycloakClient(),
            startFcmCleanup = startFcmCleanup
        )
}
