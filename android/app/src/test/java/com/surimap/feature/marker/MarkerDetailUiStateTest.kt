package com.surimap.feature.marker

import com.surimap.core.sync.HarnessSyncStatus
import com.surimap.feature.marker.data.MarkerWriteResult
import com.surimap.feature.marker.ui.MarkerDetailPhotoStatus
import com.surimap.feature.marker.ui.MarkerDetailUiState
import com.surimap.feature.marker.ui.MarkerSaveStatus
import com.surimap.feature.marker.ui.MarkerType
import com.surimap.feature.marker.ui.refreshedWith
import com.surimap.feature.marker.ui.toMarkerSaveStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkerDetailUiStateTest {

    @Test
    fun rejectedMarkerWriteIsNotShownAsPendingSync() {
        assertEquals(MarkerSaveStatus.Failed, MarkerWriteResult.Blocked.toMarkerSaveStatus())
        assertEquals(MarkerSaveStatus.FinalError, MarkerWriteResult.Rejected("outbox-1").toMarkerSaveStatus())
        assertEquals(
            MarkerSaveStatus.PendingSync,
            MarkerWriteResult.Enqueued("op-1", "outbox-1", HarnessSyncStatus.PENDING_SEND).toMarkerSaveStatus()
        )
    }

    @Test
    fun mutationStatusFollowsOutboxStatus() {
        val expected =
            mapOf(
                "PENDING" to MarkerSaveStatus.PendingSync,
                "SENDING" to MarkerSaveStatus.Syncing,
                "ACKED" to MarkerSaveStatus.Synced,
                "PURGED" to MarkerSaveStatus.Synced,
                "FAILED_RETRYABLE" to MarkerSaveStatus.RetryableError,
                "FAILED_FINAL" to MarkerSaveStatus.FinalError
            )

        assertEquals(expected, expected.mapValues { (outboxStatus, _) -> outboxStatus.toMarkerSaveStatus() })
    }

    @Test
    fun localSaveFailureRetryFinalFailureAndAckAreShownDifferently() {
        val labels =
            MarkerSaveStatus.entries.map { status ->
                MarkerDetailUiState.ownMarker().copy(mutationStatus = status).statusLabel
            }

        assertEquals(MarkerSaveStatus.entries.size, labels.toSet().size)
    }

    @Test
    fun refreshTakesServerVersionAndPhotosButKeepsMemoBeingEdited() {
        val editing = MarkerDetailUiState.ownMarker().copy(memo = "작성 중인 메모")
        val server = MarkerDetailUiState.withPhotoProgress().copy(memo = "서버 메모", version = 4)

        val refreshed = editing.refreshedWith(server)

        assertEquals("작성 중인 메모", refreshed.memo)
        assertEquals(4L, refreshed.version)
        assertEquals(server.photos, refreshed.photos)
    }

    @Test
    fun refreshAfterServerDeleteDisablesEditing() {
        val own = MarkerDetailUiState.ownMarker()

        val refreshed = own.refreshedWith(MarkerDetailUiState.unavailable(own.markerId))

        assertEquals(own.memo, refreshed.memo)
        assertFalse(refreshed.canEdit)
        assertFalse(refreshed.canDelete)
    }

    @Test
    fun ownMarkerAllowsEditAndExplicitDeleteButton() {
        val own = MarkerDetailUiState.ownMarker()

        assertTrue(own.canEdit)
        assertTrue(own.canSave)
        assertTrue(own.canDelete)
        assertTrue(own.visibleText().any { it.contains("저장") })
        assertTrue(own.visibleText().any { it.contains("삭제") })
        assertTrue(own.visibleText().contains("촬영"))
        assertTrue(own.visibleText().contains("앨범"))
        assertFalse(own.visibleText().any { it.contains("SecurityContext") || it.contains("createdByAccountId") })
        assertFalse(own.visibleText().contains(own.markerType.apiValue))
        assertFalse(own.longPressDeleteEnabled)
    }

    @Test
    fun otherAccountMarkerIsReadonlyAndHidesEditDeleteActions() {
        val readonly = MarkerDetailUiState.readonlyOtherAccount()

        assertFalse(readonly.canEdit)
        assertFalse(readonly.canDelete)
        assertTrue(readonly.visibleText().any { it.contains("읽기 전용") })
        assertFalse(readonly.visibleText().any { it == "저장" })
        assertFalse(readonly.visibleText().any { it == "삭제" })
        assertFalse(readonly.visibleText().contains("촬영"))
        assertFalse(readonly.visibleText().contains("앨범"))
    }

    @Test
    fun unavailableMarkerDisablesMutationActionsAndShowsFailureStatus() {
        val unavailable = MarkerDetailUiState.unavailable("missing-marker")

        assertFalse(unavailable.canEdit)
        assertFalse(unavailable.canSave)
        assertFalse(unavailable.canDelete)
        assertTrue(unavailable.visibleText().any { it.contains("읽기 전용") })
        assertTrue(unavailable.visibleText().any { it.contains("조회 실패") })
        assertTrue(unavailable.visibleText().any { it.contains("저장 실패") })
    }

    @Test
    fun loadingMarkerUsesPreviewSummaryAndSuppressesActions() {
        val loading =
            MarkerDetailUiState.loading(
                markerId = "marker-123",
                markerType = MarkerType.CLUE,
                title = "의류 발견"
            )

        assertTrue(loading.loading)
        assertFalse(loading.canEdit)
        assertFalse(loading.canSave)
        assertFalse(loading.canDelete)
        assertTrue(loading.visibleText().contains("마커 정보 불러오는 중"))
        assertTrue(loading.visibleText().contains("의류 발견"))
        assertFalse(loading.visibleText().contains("저장"))
        assertFalse(loading.visibleText().contains("촬영"))
        assertFalse(loading.visibleText().contains("앨범"))
    }

    @Test
    fun deleteRequiresConfirmDialogAfterExplicitDeleteRequest() {
        val confirming = MarkerDetailUiState.ownMarker(showDeleteConfirm = true)

        assertTrue(confirming.canDelete)
        assertTrue(confirming.showDeleteConfirm)
        assertTrue(confirming.visibleText().any { it.contains("삭제 확인") })
        assertTrue(confirming.visibleText().any { it.contains("마커를 삭제합니다") })
    }

    @Test
    fun photoRowsShowAttachAndDeleteProgress() {
        val state = MarkerDetailUiState.withPhotoProgress()

        assertTrue(state.photos.any { it.status == MarkerDetailPhotoStatus.Attaching })
        assertTrue(state.photos.any { it.status == MarkerDetailPhotoStatus.Deleting })
        assertTrue(state.visibleText().any { it.contains("첨부 중") })
        assertTrue(state.visibleText().any { it.contains("삭제 진행 중") })
    }
}
