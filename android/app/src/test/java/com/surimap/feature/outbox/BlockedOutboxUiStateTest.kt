package com.surimap.feature.outbox

import com.surimap.feature.outbox.ui.BlockedOutboxReason
import com.surimap.feature.outbox.ui.BlockedOutboxRetryNotice
import com.surimap.feature.outbox.ui.BlockedOutboxUiState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockedOutboxUiStateTest {

    @Test
    fun blockedDiagnosticGroupsOnlyUserActionRequiredFailures() {
        val state = BlockedOutboxUiState.blockedFixture()

        assertEquals(4, state.blockedCount)
        assertTrue(state.canEnterDiagnostic)
        assertTrue(state.visibleText().any { it.contains("처리 불가 4건") })
        assertTrue(state.visibleText().any { it.contains("문의 안내") })
        assertTrue(state.visibleText().any { it.contains("종료된 사건 전송 차단") })
        assertTrue(state.visibleText().any { it.contains("단말 배정 확인 필요") })
        assertTrue(state.visibleText().any { it.contains("자동 재시도 한도 초과") })
        assertTrue(state.visibleText().any { it.contains("지금 재시도") })
        assertTrue(state.visibleText().any { it.contains("저장 데이터 검증 실패") })
        assertFalse(state.visibleText().any { it.contains("batch") || it.contains("finalize") || it.contains("패키지") })
    }

    @Test
    fun normalPendingQueueDoesNotExposeDiagnosticEntry() {
        val normal = BlockedOutboxUiState.normalPendingFixture()

        assertEquals(0, normal.blockedCount)
        assertFalse(normal.canEnterDiagnostic)
        assertFalse(normal.visibleText().any { it.contains("문의 안내") })
        assertFalse(normal.visibleText().any { it.contains("처리 불가") })
        assertTrue(normal.visibleText().any { it.contains("자동 처리 대기 12건") })
        assertTrue(normal.visibleText().any { it.contains("사용자 조치 불요") })
    }

    @Test
    fun blockedReasonsKeepSafeCopyWithoutRawErrors() {
        val labels = BlockedOutboxReason.entries.map { it.errorCode }

        assertEquals(
            listOf(
                "incident_closed",
                "police_phone_not_assigned",
                "retry_exhausted",
                "payload_validation_failure",
                "clock_resync_required",
                "retryable_network",
                "police_phone_access_required"
            ),
            labels
        )
        val visibleText = BlockedOutboxUiState.blockedFixture().visibleText()

        assertFalse(
            visibleText.any { text ->
                text.contains("Exception") ||
                    text.contains("http_") ||
                    labels.any(text::contains)
            }
        )
    }

    @Test
    fun retryNoticesUseAgreedCopy() {
        // when
        val messages = BlockedOutboxRetryNotice.entries.associate { it to it.message }

        // then
        assertEquals(
            mapOf(
                BlockedOutboxRetryNotice.Requeued to "다시 보내기를 시작했습니다.",
                BlockedOutboxRetryNotice.WaitingForConnection to
                    "서버 응답을 확인하지 못했습니다. 연결되면 다시 보냅니다.",
                BlockedOutboxRetryNotice.IncidentClosed to "종료된 사건이라 다시 보낼 수 없습니다.",
                BlockedOutboxRetryNotice.ClockResyncRequired to "통신이 연결된 뒤 다시 시도해 주세요.",
                BlockedOutboxRetryNotice.LoginRequired to "다시 로그인한 뒤 시도해 주세요.",
                BlockedOutboxRetryNotice.ServerRejected to "서버가 요청을 거절했습니다. IT 부서에 알려 주세요.",
                BlockedOutboxRetryNotice.AlreadyHandled to "이미 전송을 기다리거나 처리된 기록입니다."
            ),
            messages
        )
    }

    @Test
    fun appBlockedOutboxRouteUsesRoomDiagnosticsAndRequeueApiInsteadOfSampleState() {
        val source = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()

        assertTrue(source.contains("BlockedOutboxStateLoader"))
        assertTrue(source.contains("RoomOutboxRequeue"))
        assertTrue(source.contains("requestRequeue = requeueClient::requeue"))
        assertTrue(source.contains("retryNotice = blockedOutboxRetry.retry(item.operationId)"))
        assertTrue(source.contains("retryNotice = retryNotice"))
        assertFalse(source.contains("BlockedOutboxRouteScreen(onBack"))
    }
}
