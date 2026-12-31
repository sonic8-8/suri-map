package com.surimap.feature.bootstrap

import android.os.Looper
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.surimap.feature.bootstrap.ui.AuthBootstrapFailureReason
import com.surimap.feature.bootstrap.ui.AuthBootstrapOutcome
import com.surimap.feature.bootstrap.ui.AuthBootstrapScreen
import com.surimap.feature.bootstrap.ui.AuthBootstrapUiState
import com.surimap.feature.outbox.ui.BlockedOutboxRetryNotice
import com.surimap.ui.theme.SuriMapTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp")
class AuthBootstrapLoginNoticeTest {
    @Test
    fun loginScreenShowsNoticePassedOnSessionExpiry() {
        // given
        val notice = BlockedOutboxRetryNotice.LoginRequired.message

        // when
        val visibleTexts = visibleTextsOfLoginScreen(notice)

        // then
        assertEquals(1, visibleTexts.count { it == notice })
        assertTrue(visibleTexts.contains("SSO 계정 인증"))
    }

    @Test
    fun loginScreenShowsNoNoticeWithoutReason() {
        // when
        val visibleTexts = visibleTextsOfLoginScreen(notice = null)

        // then
        assertFalse(visibleTexts.contains(BlockedOutboxRetryNotice.LoginRequired.message))
        assertTrue(visibleTexts.contains("SSO 계정 인증"))
    }

    @Test
    fun appPassesNoticeToLoginScreenOnlyForRejectedRetry() {
        // when
        val source = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()

        // then
        assertTrue(
            source.contains(
                "onSessionExpired = { expireSession(BlockedOutboxRetryNotice.LoginRequired.message) }"
            )
        )
        assertTrue(source.contains("onSessionExpired = { expireSession(null) }"))
        assertEquals(2, source.split("loginNotice = loginNotice").size - 1)
        assertTrue(Regex("""onLoggedIn = \{ oidcSession ->\s+loginNotice = null""").containsMatchIn(source))
    }

    private fun visibleTextsOfLoginScreen(notice: String?): List<String> {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val composeView = ComposeView(controller.get())
        composeView.setContent {
            SuriMapTheme {
                AuthBootstrapScreen(
                    state = AuthBootstrapUiState.fromOutcome(
                        outcome = AuthBootstrapOutcome.Blocked(AuthBootstrapFailureReason.AuthenticationRequired),
                        apiBaseUrl = "https://suri-map.internal"
                    ),
                    loginNotice = notice
                )
            }
        }
        controller.get().setContentView(composeView)
        shadowOf(Looper.getMainLooper()).idle()
        val texts = (composeView as ViewGroup).root().semanticsOwner.unmergedRootSemanticsNode.visibleTexts()
        controller.pause().stop().destroy()
        return texts
    }

    private fun ViewGroup.root(): RootForTest = getChildAt(0) as RootForTest

    private fun SemanticsNode.visibleTexts(): List<String> {
        val own =
            if (boundsInRoot.isEmpty) {
                emptyList()
            } else {
                config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            }
        return own + children.flatMap { it.visibleTexts() }
    }
}
