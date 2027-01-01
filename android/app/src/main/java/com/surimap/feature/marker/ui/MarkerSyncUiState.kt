package com.surimap.feature.marker.ui

import com.surimap.core.database.MarkerPhotoUploadStatus
import com.surimap.core.database.MarkerPhotoUploadWithOutbox
import com.surimap.core.database.OutboxDao
import com.surimap.core.sync.OutboxStatus
import com.surimap.feature.marker.data.MarkerWriteResult
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

fun String.toMarkerSaveStatus(): MarkerSaveStatus = when (OutboxStatus.valueOf(this)) {
    OutboxStatus.PENDING -> MarkerSaveStatus.PendingSync
    OutboxStatus.SENDING -> MarkerSaveStatus.Syncing
    OutboxStatus.ACKED, OutboxStatus.PURGED -> MarkerSaveStatus.Synced
    OutboxStatus.FAILED_RETRYABLE -> MarkerSaveStatus.RetryableError
    OutboxStatus.FAILED_FINAL -> MarkerSaveStatus.FinalError
}

fun OutboxDao.observeMarkerSaveStatus(outboxId: String): Flow<Pair<String, MarkerSaveStatus>> =
    observeById(outboxId).map { row ->
        outboxId to (row?.idempotencyStatus?.toMarkerSaveStatus() ?: MarkerSaveStatus.IncidentClosed)
    }

fun MarkerWriteResult.toMarkerSaveStatus(): MarkerSaveStatus = when (this) {
    MarkerWriteResult.Blocked -> MarkerSaveStatus.Failed
    is MarkerWriteResult.Rejected -> MarkerSaveStatus.FinalError
    is MarkerWriteResult.Enqueued -> MarkerSaveStatus.PendingSync
}

// 서버 반영을 확인한 뒤 다시 읽은 마커로 바꾼다. 사용자가 고치고 있는 메모와 요청 상태는 그대로 둔다.
fun MarkerDetailUiState.refreshedWith(loaded: MarkerDetailUiState): MarkerDetailUiState = if (loaded.version <= 0) {
    copy(canEditByContext = false)
} else {
    loaded.copy(memo = memo, mutationStatus = mutationStatus, showDeleteConfirm = showDeleteConfirm)
}

// 서버에 있는 사진 뒤에 아직 서버 응답에 없는 업로드 작업을 붙인다. 첨부가 끝나지 않은 사진은 업로드 작업의 상태로 표시한다.
fun List<MarkerPhotoUploadWithOutbox>.toDetailPhotoUiStates(
    serverPhotos: List<MarkerDetailPhotoUiState>
): List<MarkerDetailPhotoUiState> {
    val unfinishedPhotoIds =
        filter { it.detailPhotoStatus() != MarkerDetailPhotoStatus.Attached }.map { it.upload.photoId }
    val shownServerPhotos = serverPhotos.filterNot { it.photoId in unfinishedPhotoIds }
    val serverPhotoIds = shownServerPhotos.map { it.photoId }
    val localPhotos =
        filterNot { it.upload.photoId in serverPhotoIds }.mapIndexed { index, item ->
            val status = item.detailPhotoStatus()
            MarkerDetailPhotoUiState(
                photoId = item.upload.photoId ?: item.upload.uploadId,
                label = "사진 ${shownServerPhotos.size + index + 1}",
                status = status,
                progress = if (status == MarkerDetailPhotoStatus.Attaching) item.uploadProgress() else 1f,
                contentType = item.upload.contentType,
                sizeBytes = item.upload.sizeBytes,
                uploadId = item.upload.uploadId
            )
        }
    return shownServerPhotos + localPhotos
}

fun List<MarkerPhotoUploadWithOutbox>.toCreatePhotoUiStates(): List<MarkerPhotoUiState> = mapIndexed { index, item ->
    val upload = item.upload
    val uploaded = upload.status == MarkerPhotoUploadStatus.UPLOADED.name
    MarkerPhotoUiState(
        fileName = "사진 ${index + 1}",
        stage = if (uploaded) MarkerPhotoStage.Attach else MarkerPhotoStage.ObjectStorageUpload,
        progress = if (uploaded) 1f else 0.55f,
        localId = upload.uploadId,
        photoId = upload.photoId,
        contentType = upload.contentType,
        sizeBytes = upload.sizeBytes,
        width = upload.width,
        height = upload.height,
        clientTs = Instant.ofEpochMilli(upload.createdAtMillis),
        retryAvailable = upload.status == MarkerPhotoUploadStatus.FAILED.name
    )
}

private fun MarkerPhotoUploadWithOutbox.detailPhotoStatus(): MarkerDetailPhotoStatus = when {
    upload.status == MarkerPhotoUploadStatus.FAILED.name -> MarkerDetailPhotoStatus.Failed
    else ->
        when (outboxStatus?.toMarkerSaveStatus()) {
            MarkerSaveStatus.Synced -> MarkerDetailPhotoStatus.Attached
            MarkerSaveStatus.FinalError -> MarkerDetailPhotoStatus.Failed
            else -> MarkerDetailPhotoStatus.Attaching
        }
}

private fun MarkerPhotoUploadWithOutbox.uploadProgress(): Float =
    if (upload.status == MarkerPhotoUploadStatus.UPLOADED.name) 0.9f else 0.55f
