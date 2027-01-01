package com.surimap.feature.outbox.data

import com.surimap.core.database.OutboxDao
import com.surimap.core.network.OutboxRequeueNetworkRequest
import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.sync.ClockSyncSnapshot
import com.surimap.core.sync.OutboxRequeueResult
import com.surimap.core.sync.OutboxStatus
import com.surimap.core.sync.RoomOutboxRequeue
import com.surimap.feature.marker.data.MarkerPhotoUploadStore
import com.surimap.feature.outbox.ui.BlockedOutboxRetryNotice
import java.io.IOException
import java.time.Instant
import org.json.JSONObject

class BlockedOutboxRetry(
    private val outboxDao: OutboxDao,
    private val outboxRequeue: RoomOutboxRequeue,
    private val photoUploads: MarkerPhotoUploadStore,
    private val syncClock: suspend (incidentId: String) -> Boolean,
    private val clockSnapshot: () -> ClockSyncSnapshot,
    private val requestRequeue: suspend (OutboxRequeueNetworkRequest) -> SuriMapApiResponse,
    private val scheduleReplay: (incidentId: String, policePhoneId: String) -> Unit,
    private val onSessionExpired: () -> Unit
) {
    suspend fun retry(operationId: String): BlockedOutboxRetryNotice {
        val row = outboxDao.findByOperationId(operationId) ?: return BlockedOutboxRetryNotice.AlreadyHandled
        val incidentId = row.incidentId?.takeIf(String::isNotBlank) ?: return BlockedOutboxRetryNotice.AlreadyHandled
        val calibration = if (syncClock(incidentId)) clockSnapshot() else null
        val response =
            try {
                requestRequeue(
                    OutboxRequeueNetworkRequest(
                        operationId = row.operationId,
                        incidentId = incidentId,
                        reason = USER_RETRY,
                        clientTs = Instant.now().toString(),
                        recordedAt = Instant.ofEpochMilli(row.clientRequestedAt).toString(),
                        clockOffsetMs = calibration?.clockOffsetMs,
                        clockSyncedAt = calibration?.clockSyncedAt?.toString(),
                        attemptCount = row.attemptCount,
                        policePhoneId = row.policePhoneId
                    )
                )
            } catch (_: IOException) {
                null
            }

        if (response?.errorCode == "incident_closed") {
            return deleteRejectedRecord(row.outboxId)
        }
        if (response?.statusCode == 401) {
            onSessionExpired()
            return BlockedOutboxRetryNotice.LoginRequired
        }
        if (response?.statusCode in 400..499) {
            return BlockedOutboxRetryNotice.ServerRejected
        }
        val accepted = response?.takeIf { it.isSuccessful }?.accepted()
        if (accepted == false) {
            return BlockedOutboxRetryNotice.ClockResyncRequired
        }

        val result = outboxRequeue.requeue(operationId, USER_RETRY, calibration)
        if (result == OutboxRequeueResult.REQUEUED || result == OutboxRequeueResult.NOT_RETRYABLE) {
            scheduleReplay(incidentId, row.policePhoneId)
        }
        return result.toNotice(accepted = accepted == true)
    }

    private suspend fun deleteRejectedRecord(outboxId: String): BlockedOutboxRetryNotice {
        val deleted =
            photoUploads.deleteWithRecord(outboxId) {
                outboxDao.deleteUnsentRecord(
                    outboxId,
                    listOf(OutboxStatus.PENDING.name, OutboxStatus.FAILED_RETRYABLE.name)
                )
            }
        return if (deleted) BlockedOutboxRetryNotice.IncidentClosed else BlockedOutboxRetryNotice.AlreadyHandled
    }

    private fun OutboxRequeueResult.toNotice(accepted: Boolean): BlockedOutboxRetryNotice = when (this) {
        OutboxRequeueResult.REQUEUED ->
            if (accepted) BlockedOutboxRetryNotice.Requeued else BlockedOutboxRetryNotice.WaitingForConnection
        OutboxRequeueResult.INCIDENT_CLOSED -> BlockedOutboxRetryNotice.IncidentClosed
        OutboxRequeueResult.CLOCK_RESYNC_REQUIRED -> BlockedOutboxRetryNotice.ClockResyncRequired
        OutboxRequeueResult.NOT_RETRYABLE -> BlockedOutboxRetryNotice.AlreadyHandled
    }

    private fun SuriMapApiResponse.accepted(): Boolean? =
        runCatching { JSONObject(body.orEmpty()).getBoolean("accepted") }.getOrNull()
}

private const val USER_RETRY = "USER_RETRY"
