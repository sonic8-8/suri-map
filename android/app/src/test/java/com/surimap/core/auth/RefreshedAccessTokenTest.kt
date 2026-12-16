package com.surimap.core.auth

import com.surimap.core.network.SuriMapNetworkException
import com.surimap.feature.bootstrap.data.OidcLoginSession
import com.surimap.feature.bootstrap.data.OidcSessionRefreshResult
import com.surimap.testing.loggedInAuthStateJson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RefreshedAccessTokenTest {
    private var stored: String? = "expired"

    @Test
    fun expiredStoredTokenIsRefreshed() {
        val token = token { refreshed("fresh") }

        assertEquals("token-fresh", token)
        assertEquals("fresh", stored)
    }

    @Test
    fun unreachableTokenServerIsANetworkFailure() {
        assertThrows(SuriMapNetworkException::class.java) { token { OidcSessionRefreshResult.Unavailable } }
    }

    @Test
    fun expiredLoginHasNoToken() {
        assertNull(token { OidcSessionRefreshResult.AuthenticationRequired })
    }

    @Test
    fun sessionRefreshedElsewhereMeanwhileIsUsed() {
        val token =
            token { loaded ->
                if (loaded == "expired") {
                    stored = "refreshed-by-screen"
                }
                refreshed(if (loaded == "expired") "late" else loaded)
            }

        assertEquals("token-refreshed-by-screen", token)
    }

    @Test
    fun logoutDuringRefreshHasNoToken() {
        val token =
            token {
                stored = null
                refreshed("late")
            }

        assertNull(token)
        assertNull(stored)
    }

    @Test
    fun otherAccountLoggedInDuringRefreshIsNotUsed() {
        val otherAccount = loggedInAuthStateJson("account-2", "refresh-2", issuedAtEpochMs = 1_000L)
        stored = loggedInAuthStateJson("account-1", "refresh-1", issuedAtEpochMs = 1_000L)

        val token =
            token { loaded ->
                stored = otherAccount
                refreshed(loaded)
            }

        assertNull(token)
        assertEquals(otherAccount, stored)
    }

    private fun token(refresh: suspend (String) -> OidcSessionRefreshResult): String? =
        runBlocking {
            refreshedAccessToken(
                load = { stored },
                refresh = refresh,
                saveIfUnchanged = { expected, refreshed ->
                    (stored == expected).also { unchanged -> if (unchanged) stored = refreshed }
                }
            )
        }

    private fun refreshed(authStateJson: String) =
        OidcSessionRefreshResult.Refreshed(
            OidcLoginSession(
                accessToken = "token-$authStateJson",
                idToken = null,
                accessTokenExpiresAtEpochMs = null,
                authStateJson = authStateJson
            )
        )
}
