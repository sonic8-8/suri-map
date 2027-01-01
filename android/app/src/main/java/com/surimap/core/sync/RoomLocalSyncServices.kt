package com.surimap.core.sync

import androidx.room.withTransaction
import com.surimap.core.database.LocalWriteDraftDao
import com.surimap.core.database.LocalWriteDraftEntity
import com.surimap.core.database.OutboxDao
import com.surimap.core.database.OutboxEntity
import com.surimap.core.database.SearchRecordingStateDao
import com.surimap.core.database.SearchRecordingStateEntity
import com.surimap.core.database.SuriMapDatabase
import com.surimap.feature.marker.data.MarkerPhotoUploadStore
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

private const val POST_CLOSE_REQUEUE_REJECTED = "post_close_requeue_rejected"
private const val CLOCK_SKEW_EXCEEDED_AFTER_RESYNC = "clock_skew_exceeded_after_resync"
private const val LOCAL_INCIDENT_CLOSED_PATH = "/_local/incident-closed"
private const val OUTBOX_RETRY_BASE_DELAY_MS = 10_000L
private const val OUTBOX_RETRY_MAX_DELAY_MS = 300_000L
private const val OUTBOX_RETRY_MAX_ATTEMPTS = 8
private const val OUTBOX_RETRY_MAX_AGE_MS = 86_400_000L
private const val OUTBOX_STALE_SENDING_AFTER_MS = 60_000L
private val incidentsWithDeletedRecords: MutableSet<String> = ConcurrentHashMap.newKeySet()

class RoomSyncClient(private val database: SuriMapDatabase) : SyncClient {
    private val outboxDao = database.outboxDao()
    private val localWriteDraftDao = database.localWriteDraftDao()
    private val searchRecordingStateDao = database.searchRecordingStateDao()

    override suspend fun enqueue(writeOperation: LocalWriteOperation): EnqueueResult =
        database.withTransaction { enqueueInTransaction(writeOperation) }

    private suspend fun enqueueInTransaction(writeOperation: LocalWriteOperation): EnqueueResult {
        val existing = outboxDao.findByIdempotencyKey(writeOperation.idempotencyKey)
        if (existing != null) {
            if (existing.requestBodyHash != writeOperation.bodyHash) {
                val failed = existing.copy(
                    idempotencyStatus = OutboxStatus.FAILED_FINAL.name,
                    localMirrorStatus = HarnessSyncStatus.FAILED.name,
                    lastError = "idempotency_mismatch"
                )
                outboxDao.upsert(failed)
                return EnqueueResult(
                    outboxId = failed.outboxId,
                    operationId = failed.operationId,
                    status = OutboxStatus.FAILED_FINAL,
                    harnessStatus = HarnessSyncStatus.FAILED
                )
            }
            return EnqueueResult(
                outboxId = existing.outboxId,
                operationId = existing.operationId,
                status = OutboxStatus.valueOf(existing.idempotencyStatus),
                harnessStatus = HarnessSyncStatus.valueOf(existing.localMirrorStatus)
            )
        }

        val knownIncidentClosedAt = outboxDao.findIncidentClosedAt(
            incidentId = writeOperation.incidentId,
            policePhoneId = writeOperation.policePhoneId
        )
        val isPostCloseWrite = knownIncidentClosedAt != null &&
            writeOperation.clientTs.toEpochMilli() > knownIncidentClosedAt

        val initialHarnessStatus = if (writeOperation.clockOffsetMs == null || writeOperation.clockSyncedAt == null) {
            HarnessSyncStatus.PENDING_LOCAL
        } else {
            HarnessSyncStatus.PENDING_SEND
        }

        val outboxId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val entity = OutboxEntity(
            outboxId = outboxId,
            operationId = writeOperation.operationId,
            incidentId = writeOperation.incidentId,
            opId = writeOperation.opId,
            policePhoneId = writeOperation.policePhoneId,
            dependencyGroup = writeOperation.dependencyGroup.name,
            parentOperationId = writeOperation.parentOperationId,
            sequence = writeOperation.sequence,
            requestMethod = writeOperation.method,
            requestPath = writeOperation.endpoint,
            payloadJson = if (isPostCloseWrite) "{}" else writeOperation.payload,
            requestBodyHash = writeOperation.bodyHash,
            idempotencyKey = writeOperation.idempotencyKey,
            idempotencyStatus = if (isPostCloseWrite) {
                OutboxStatus.FAILED_FINAL.name
            } else {
                OutboxStatus.PENDING.name
            },
            localMirrorStatus = if (isPostCloseWrite) {
                HarnessSyncStatus.FAILED.name
            } else {
                initialHarnessStatus.name
            },
            attemptCount = 0,
            firstAttemptAt = null,
            nextAttemptAt = if (isPostCloseWrite) null else now,
            clientRequestedAt = writeOperation.clientTs.toEpochMilli(),
            clockOffsetMs = writeOperation.clockOffsetMs ?: 0L,
            clockSyncedAt = (writeOperation.clockSyncedAt ?: Instant.EPOCH).toEpochMilli(),
            serverAckTs = null,
            incidentClosedAt = knownIncidentClosedAt,
            lastError = if (isPostCloseWrite) POST_CLOSE_REQUEUE_REJECTED else null,
            authorAccountId = writeOperation.accountId?.takeIf(String::isNotBlank)
        )
        outboxDao.upsert(entity)

        if (!isPostCloseWrite) {
            localWriteDraftDao.upsert(
                LocalWriteDraftEntity(
                    draftId = outboxId,
                    incidentId = writeOperation.incidentId,
                    operationId = writeOperation.operationId,
                    entityType = writeOperation.entityType ?: "unknown",
                    entityId = writeOperation.entityId,
                    payload = writeOperation.payload,
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            )
            updateSearchRecordingState(writeOperation, now)
        }

        return EnqueueResult(
            outboxId = outboxId,
            operationId = writeOperation.operationId,
            status = if (isPostCloseWrite) OutboxStatus.FAILED_FINAL else OutboxStatus.PENDING,
            harnessStatus = if (isPostCloseWrite) HarnessSyncStatus.FAILED else initialHarnessStatus
        )
    }

    private suspend fun updateSearchRecordingState(operation: LocalWriteOperation, updatedAt: Long) {
        if (operation.entityType != "search_path") {
            return
        }
        val accountId = operation.accountId?.takeIf(String::isNotBlank) ?: return
        val opId = operation.opId?.takeIf(String::isNotBlank) ?: return
        val searchPathId = operation.entityId?.takeIf(String::isNotBlank) ?: return
        val action = operation.searchRecordingAction() ?: return
        val current = searchRecordingStateDao.find(accountId, operation.incidentId)
        val clientTs = operation.clientTs.toEpochMilli()

        when (action) {
            "START" -> {
                if (current != null && (current.lifecycleStatus != "STOPPED" || current.searchPathId == searchPathId)) {
                    return
                }
                searchRecordingStateDao.upsert(
                    SearchRecordingStateEntity(
                        accountId = accountId,
                        incidentId = operation.incidentId,
                        opId = opId,
                        searchPathId = searchPathId,
                        lifecycleStatus = "ACTIVE",
                        activeStartedAt = clientTs,
                        accumulatedElapsed = 0L,
                        updatedAt = updatedAt
                    )
                )
            }

            "PAUSE" -> {
                if (current == null || current.searchPathId != searchPathId || current.lifecycleStatus != "ACTIVE") {
                    return
                }
                searchRecordingStateDao.upsert(
                    SearchRecordingStateEntity(
                        accountId = accountId,
                        incidentId = operation.incidentId,
                        opId = opId,
                        searchPathId = searchPathId,
                        lifecycleStatus = "PAUSED",
                        activeStartedAt = null,
                        accumulatedElapsed = current.elapsedAt(clientTs),
                        updatedAt = updatedAt
                    )
                )
            }

            "RESUME" -> {
                if (current == null || current.searchPathId != searchPathId || current.lifecycleStatus != "PAUSED") {
                    return
                }
                searchRecordingStateDao.upsert(
                    SearchRecordingStateEntity(
                        accountId = accountId,
                        incidentId = operation.incidentId,
                        opId = opId,
                        searchPathId = searchPathId,
                        lifecycleStatus = "ACTIVE",
                        activeStartedAt = clientTs,
                        accumulatedElapsed = current?.accumulatedElapsed ?: 0L,
                        updatedAt = updatedAt
                    )
                )
            }

            "END" -> {
                if (
                    current == null ||
                    current.searchPathId != searchPathId ||
                    current.lifecycleStatus !in setOf("ACTIVE", "PAUSED")
                ) {
                    return
                }
                searchRecordingStateDao.upsert(
                    SearchRecordingStateEntity(
                        accountId = accountId,
                        incidentId = operation.incidentId,
                        opId = opId,
                        searchPathId = searchPathId,
                        lifecycleStatus = "STOPPED",
                        activeStartedAt = null,
                        accumulatedElapsed = current.elapsedAt(clientTs),
                        updatedAt = updatedAt
                    )
                )
            }
        }
    }

    private fun LocalWriteOperation.searchRecordingAction(): String? = when {
        method == "POST" && endpoint == "/api/search-paths" -> "START"
        method == "PATCH" && endpoint.startsWith("/api/search-paths/") ->
            runCatching { JSONObject(payload).optString("action") }.getOrNull()
        else -> null
    }

    private fun SearchRecordingStateEntity?.elapsedAt(now: Long): Long {
        if (this == null) {
            return 0L
        }
        val activeElapsed = activeStartedAt?.let { (now - it).coerceAtLeast(0L) } ?: 0L
        return accumulatedElapsed + activeElapsed
    }
}

class RoomOutboxReplay(
    private val outboxDao: OutboxDao,
    private val senderForAuthor: suspend (authorAccountId: String?) -> AuthorOutboxSender,
    private val photoUploads: MarkerPhotoUploadStore?,
    private val idempotencyReplayGate: InMemoryIdempotencyReplayGate = InMemoryIdempotencyReplayGate(),
    private val accessRepairAvailable: () -> Boolean = { false },
    private val enableRetryJitter: Boolean = false,
    private val nowMillis: () -> Long = System::currentTimeMillis
) : OutboxReplay {
    // 작성 계정과 관계없이 한 sender로 보내는 생성자다. 작성 계정별 토큰을 고르지 않는 테스트에서 쓴다.
    constructor(
        outboxDao: OutboxDao,
        sender: OutboxSender,
        idempotencyReplayGate: InMemoryIdempotencyReplayGate = InMemoryIdempotencyReplayGate(),
        accessRepairAvailable: () -> Boolean = { false },
        enableRetryJitter: Boolean = false,
        nowMillis: () -> Long = System::currentTimeMillis
    ) : this(
        outboxDao = outboxDao,
        senderForAuthor = { AuthorOutboxSender.Ready(sender) },
        photoUploads = null,
        idempotencyReplayGate = idempotencyReplayGate,
        accessRepairAvailable = accessRepairAvailable,
        enableRetryJitter = enableRetryJitter,
        nowMillis = nowMillis
    )

    private val staleClockSyncAfterMs = 300_000L
    private val unsentStatuses =
        listOf(OutboxStatus.PENDING.name, OutboxStatus.SENDING.name, OutboxStatus.FAILED_RETRYABLE.name)

    override suspend fun flushPending(policePhoneId: String, incidentId: String): OutboxReplayResult =
        replayLock.withLock { flushPendingInOrder(policePhoneId, incidentId) }

    private suspend fun flushPendingInOrder(policePhoneId: String, incidentId: String): OutboxReplayResult {
        val now = nowMillis()
        outboxDao.rejectPostCloseRows(incidentId, policePhoneId)
        outboxDao.requeueStaleSendingRows(
            incidentId = incidentId,
            policePhoneId = policePhoneId,
            now = now,
            staleBefore = now - OUTBOX_STALE_SENDING_AFTER_MS
        )
        if (accessRepairAvailable()) {
            outboxDao.requeueAccessRepairRequiredRows(incidentId, policePhoneId, now, staleClockSyncAfterMs)
        }
        val candidates = outboxDao.findReplayCandidates(incidentId, policePhoneId, now, staleClockSyncAfterMs)
        var attemptedCount = 0
        var ackedCount = 0
        var retryableFailureCount = 0
        var accessRepairRequiredCount = 0
        var finalFailureCount = 0
        var waitingForAccessTokenCount = 0
        val senders = mutableMapOf<String?, AuthorOutboxSender>()
        // 근무 종료 요청이 앞선 기록을 기다리거나 기록이 앞선 근무 요청을 기다리면 그 작성 계정의 뒤 기록도 보내지 않는다.
        // 다른 작성 계정의 기록은 계속 전송된다.
        val blockedAuthors = mutableSetOf<String?>()
        for (row in candidates) {
            if (row.authorAccountId in blockedAuthors) {
                continue
            }
            val sender =
                when (val choice = senders.getOrPut(row.authorAccountId) { senderForAuthor(row.authorAccountId) }) {
                    is AuthorOutboxSender.Ready -> choice.sender
                    AuthorOutboxSender.NoToken -> continue
                    AuthorOutboxSender.TokenUnavailable -> {
                        waitingForAccessTokenCount += 1
                        continue
                    }
                }
            if (isWaitingForDutyShift(row) || isDutyShiftEndBlocked(row)) {
                blockedAuthors += row.authorAccountId
                continue
            }

            if (row.incidentClosedAt != null && row.clientRequestedAt > row.incidentClosedAt) {
                saveFailure(row.outboxId, OutboxStatus.FAILED_FINAL, POST_CLOSE_REQUEUE_REJECTED, now)
                attemptedCount += 1
                finalFailureCount += 1
                continue
            }

            val sending = row.copy(
                idempotencyStatus = OutboxStateMachine.transition(
                    OutboxStatus.valueOf(row.idempotencyStatus),
                    OutboxEvent.REPLAY_STARTED
                ).name,
                localMirrorStatus = HarnessSyncStatus.SENDING.name,
                firstAttemptAt = row.firstAttemptAt ?: now,
                nextAttemptAt = null,
                attemptCount = row.attemptCount + 1
            )
            val started =
                outboxDao.startSendingIfUnchanged(
                    outboxId = row.outboxId,
                    readStatus = row.idempotencyStatus,
                    readAttemptCount = row.attemptCount,
                    sendingStatus = sending.idempotencyStatus,
                    now = now
                )
            if (started == 0) {
                continue
            }
            attemptedCount += 1

            when (idempotencyReplayGate.reserve(sending.idempotencyKey, sending.requestBodyHash)) {
                IdempotencyReplayDecision.MISMATCH -> {
                    saveFailure(sending.outboxId, OutboxStatus.FAILED_FINAL, "idempotency_mismatch", now)
                    finalFailureCount += 1
                }

                IdempotencyReplayDecision.REPLAYED -> {
                    persistAck(sending, nowMillis())
                    ackedCount += 1
                }

                IdempotencyReplayDecision.ACCEPTED -> {
                    when (sender.send(sending)) {
                        SendResult.ACKED -> {
                            idempotencyReplayGate.markAcked(sending.idempotencyKey)
                            persistAck(sending, nowMillis())
                            ackedCount += 1
                        }

                        SendResult.RETRYABLE_FAILURE -> {
                            val retryableError = sender.retryableFailureErrorCode() ?: "network_unavailable"
                            if (isAccessRepairRequired(retryableError)) {
                                saveFailure(sending.outboxId, OutboxStatus.FAILED_RETRYABLE, retryableError, now)
                                accessRepairRequiredCount += 1
                            } else if (retryLimitReached(sending, now)) {
                                saveFailure(sending.outboxId, OutboxStatus.FAILED_FINAL, retryableError, now)
                                finalFailureCount += 1
                            } else {
                                saveFailure(
                                    outboxId = sending.outboxId,
                                    status = OutboxStatus.FAILED_RETRYABLE,
                                    lastError = retryableError,
                                    now = now,
                                    nextAttemptAt = now + retryDelayMs(sending, sender.retryAfterDelayMs())
                                )
                                retryableFailureCount += 1
                            }
                        }

                        SendResult.FINAL_FAILURE -> {
                            val finalError = sender.finalFailureErrorCode() ?: "invalid_payload"
                            if (finalError == "incident_closed") {
                                deleteRejectedRecord(sending.outboxId, incidentId)
                            } else {
                                saveFailure(sending.outboxId, OutboxStatus.FAILED_FINAL, finalError, now)
                            }
                            finalFailureCount += 1
                        }
                    }
                }
            }
        }
        return OutboxReplayResult(
            attemptedCount = attemptedCount,
            ackedCount = ackedCount,
            retryableFailureCount = retryableFailureCount,
            accessRepairRequiredCount = accessRepairRequiredCount,
            finalFailureCount = finalFailureCount,
            waitingForAccessTokenCount = waitingForAccessTokenCount,
            waitingForNextAttemptCount =
            outboxDao.countRowsWaitingForNextAttempt(incidentId, policePhoneId, now, staleClockSyncAfterMs)
        )
    }

    private suspend fun isWaitingForDutyShift(row: OutboxEntity): Boolean {
        val blockerCount = outboxDao.countUnresolvedLowerSequenceDutyShiftRows(
            incidentId = row.incidentId ?: return false,
            policePhoneId = row.policePhoneId,
            opId = row.opId,
            authorAccountId = row.authorAccountId,
            sequence = row.sequence
        )
        return blockerCount > 0
    }

    private suspend fun isDutyShiftEndBlocked(row: OutboxEntity): Boolean {
        if (!isDutyShiftEnd(row)) {
            return false
        }
        val blockerCount = outboxDao.countUnresolvedLowerSequenceSourceRows(
            incidentId = row.incidentId ?: return false,
            policePhoneId = row.policePhoneId,
            opId = row.opId,
            authorAccountId = row.authorAccountId,
            sequence = row.sequence
        )
        return blockerCount > 0
    }

    private fun isDutyShiftEnd(row: OutboxEntity): Boolean = row.dependencyGroup == DependencyGroup.DUTY_SHIFT.name &&
        row.requestMethod == "PATCH" &&
        row.requestPath.startsWith("/api/duty-shifts/") &&
        row.payloadJson.contains("\"action\":\"END\"")

    private fun retryLimitReached(row: OutboxEntity, now: Long): Boolean {
        val firstAttemptAt = row.firstAttemptAt
        return row.attemptCount >= OUTBOX_RETRY_MAX_ATTEMPTS ||
            (firstAttemptAt != null && now - firstAttemptAt >= OUTBOX_RETRY_MAX_AGE_MS)
    }

    private fun retryDelayMs(row: OutboxEntity, retryAfterDelayMs: Long?): Long {
        val attemptCount = row.attemptCount
        var delayMs = OUTBOX_RETRY_BASE_DELAY_MS
        repeat((attemptCount - 1).coerceAtLeast(0)) {
            delayMs = (delayMs * 2).coerceAtMost(OUTBOX_RETRY_MAX_DELAY_MS)
        }
        val jittered = if (enableRetryJitter) {
            applyStableJitter(delayMs, row.operationId, attemptCount)
                .coerceAtMost(OUTBOX_RETRY_MAX_DELAY_MS)
        } else {
            delayMs
        }
        return maxOf(jittered, retryAfterDelayMs ?: 0L).coerceAtMost(OUTBOX_RETRY_MAX_DELAY_MS)
    }

    private fun applyStableJitter(delayMs: Long, operationId: String, attemptCount: Int): Long {
        val bucket = kotlin.math.abs("$operationId:$attemptCount".hashCode() % 41) - 20
        val multiplier = 1.0 + (bucket / 100.0)
        return (delayMs * multiplier).roundToLong().coerceAtLeast(0L)
    }

    private fun isAccessRepairRequired(errorCode: String): Boolean =
        errorCode in setOf("police_phone_required", "http_401")

    private suspend fun persistAck(row: OutboxEntity, serverAckTs: Long) {
        outboxDao.updateDeliveryState(
            outboxId = row.outboxId,
            status = OutboxStatus.ACKED.name,
            localMirrorStatus = HarnessSyncStatus.SYNCED.name,
            nextAttemptAt = null,
            serverAckTs = serverAckTs,
            lastError = null,
            replaceableStatuses = unsentStatuses + OutboxStatus.FAILED_FINAL.name
        )
        outboxDao.markLocalMarkerSyncStatusByOutboxId(
            outboxId = row.outboxId,
            syncStatus = HarnessSyncStatus.SYNCED.name,
            updatedAtMillis = serverAckTs
        )
        outboxDao.deleteLocalWriteDraftByOutboxId(row.outboxId)
    }

    private suspend fun deleteRejectedRecord(outboxId: String, incidentId: String) {
        val deleteRecord = suspend {
            outboxDao.deleteUnsentRecord(outboxId, unsentStatuses) { incidentsWithDeletedRecords += incidentId }
        }
        photoUploads?.deleteWithRecord(outboxId, deleteRecord) ?: deleteRecord()
    }

    private suspend fun saveFailure(
        outboxId: String,
        status: OutboxStatus,
        lastError: String,
        now: Long,
        nextAttemptAt: Long? = null
    ) {
        val saved =
            outboxDao.updateDeliveryState(
                outboxId = outboxId,
                status = status.name,
                localMirrorStatus = HarnessSyncStatus.FAILED.name,
                nextAttemptAt = nextAttemptAt,
                serverAckTs = null,
                lastError = lastError,
                replaceableStatuses = unsentStatuses
            )
        if (saved > 0) {
            outboxDao.markLocalMarkerSyncStatusByOutboxId(outboxId, HarnessSyncStatus.FAILED.name, now)
        }
    }

    private companion object {
        val replayLock = Mutex()
    }
}

class RoomOutboxRequeue(private val outboxDao: OutboxDao) : OutboxRequeue {
    private val staleClockSyncAfterMs = 300_000L

    override suspend fun requeue(
        operationId: String,
        reason: String,
        calibration: ClockSyncSnapshot?
    ): OutboxRequeueResult {
        val saved = outboxDao.findByOperationId(operationId) ?: return OutboxRequeueResult.NOT_RETRYABLE
        if (saved.idempotencyStatus != OutboxStatus.FAILED_RETRYABLE.name) {
            return OutboxRequeueResult.NOT_RETRYABLE
        }
        if (isPostCloseRow(saved)) {
            val rejected =
                saved.copy(
                    idempotencyStatus = OutboxStatus.FAILED_FINAL.name,
                    localMirrorStatus = HarnessSyncStatus.FAILED.name,
                    nextAttemptAt = null,
                    lastError = POST_CLOSE_REQUEUE_REJECTED
                )
            return saveIfStillRetryable(rejected, OutboxRequeueResult.INCIDENT_CLOSED)
        }

        val now = System.currentTimeMillis()
        val row =
            saved.copy(
                clockOffsetMs = calibration?.clockOffsetMs ?: saved.clockOffsetMs,
                clockSyncedAt = calibration?.clockSyncedAt?.toEpochMilli() ?: saved.clockSyncedAt
            )

        if (isClockStale(row)) {
            val waitingForClock =
                row.copy(
                    idempotencyStatus = OutboxStatus.FAILED_RETRYABLE.name,
                    localMirrorStatus = HarnessSyncStatus.FAILED.name,
                    nextAttemptAt = now + 10_000L,
                    lastError = CLOCK_SKEW_EXCEEDED_AFTER_RESYNC
                )
            return saveIfStillRetryable(waitingForClock, OutboxRequeueResult.CLOCK_RESYNC_REQUIRED)
        }

        val requeued =
            row.copy(
                idempotencyStatus = OutboxStatus.PENDING.name,
                localMirrorStatus = HarnessSyncStatus.PENDING_SEND.name,
                nextAttemptAt = now,
                lastError = row.lastError?.takeUnless { it == CLOCK_SKEW_EXCEEDED_AFTER_RESYNC } ?: reason
            )
        return saveIfStillRetryable(requeued, OutboxRequeueResult.REQUEUED)
    }

    private suspend fun saveIfStillRetryable(row: OutboxEntity, result: OutboxRequeueResult): OutboxRequeueResult {
        val saved =
            outboxDao.updateDeliveryState(
                outboxId = row.outboxId,
                status = row.idempotencyStatus,
                localMirrorStatus = row.localMirrorStatus,
                nextAttemptAt = row.nextAttemptAt,
                serverAckTs = row.serverAckTs,
                lastError = row.lastError,
                replaceableStatuses = listOf(OutboxStatus.FAILED_RETRYABLE.name),
                clockOffsetMs = row.clockOffsetMs,
                clockSyncedAt = row.clockSyncedAt
            )
        return if (saved > 0) result else OutboxRequeueResult.NOT_RETRYABLE
    }

    suspend fun diagnosticsForOperation(operationId: String): OutboxDiagnosticsView? {
        val row = outboxDao.findByOperationId(operationId) ?: return null
        return OutboxDiagnosticsClassifier.classify(row)
    }

    private fun isClockStale(row: OutboxEntity): Boolean {
        val referenceTs = if (row.clientRequestedAt > 0L) row.clientRequestedAt else System.currentTimeMillis()
        return row.clockSyncedAt <= 0L || (referenceTs - row.clockSyncedAt) > staleClockSyncAfterMs
    }

    private fun isPostCloseRow(row: OutboxEntity): Boolean =
        row.incidentClosedAt != null && row.clientRequestedAt > row.incidentClosedAt
}

class LocalSyncPurgeHookAdapter(
    private val outboxDao: OutboxDao,
    private val localWriteDraftDao: LocalWriteDraftDao,
    private val searchRecordingStateDao: SearchRecordingStateDao,
    private val closeDrainReplay: OutboxReplay,
    private val scheduleReplay: (OutboxReplayWorkRequest) -> Unit,
    private val apiBaseUrl: String
) : LocalSyncPurgeHook {

    override suspend fun purgeIncidentLocalSync(
        incidentId: String,
        purgeRunId: String,
        closedAt: String,
        purgeDeadlineTs: String
    ): LocalSyncPurgeResult = try {
        val purgeRows = outboxDao.findPurgeAccountingRowsByIncidentId(incidentId)
        for (row in purgeRows) {
            if (row.idempotencyStatus == OutboxStatus.ACKED.name) {
                outboxDao.markAckedPurged(row.outboxId)
            }
            localWriteDraftDao.deleteById(row.outboxId)
        }

        val retainedRows = retainedRowsForIncident(incidentId)
        LocalSyncPurgeResult(
            status = if (retainedRows.isEmpty()) "SUCCEEDED" else "WAITING_FOR_SYNC",
            purgedCount = purgeRows.size,
            retainedCount = retainedRows.size,
            retainedRows = retainedRows,
            orderedCleanupSteps = cleanupSteps(hasRetainedRows = retainedRows.isNotEmpty()),
            errorCode = null,
            hasDeletedRecords = incidentId in incidentsWithDeletedRecords
        )
    } catch (exception: RuntimeException) {
        LocalSyncPurgeResult(
            status = "FAILED_RETRYABLE",
            purgedCount = 0,
            retainedCount = 0,
            retainedRows = emptyList(),
            orderedCleanupSteps = cleanupSteps(hasRetainedRows = false),
            errorCode = "local_delete_retryable"
        )
    }

    override suspend fun handleIncidentClosed(
        incidentId: String,
        policePhoneId: String,
        closedAt: String,
        purgeRunId: String
    ): LocalSyncPurgeResult {
        val closedAtMillis = Instant.parse(closedAt).toEpochMilli()
        recordIncidentClosure(
            incidentId = incidentId,
            policePhoneId = policePhoneId,
            closedAtMillis = closedAtMillis,
            purgeRunId = purgeRunId
        )
        outboxDao.markIncidentClosed(
            incidentId = incidentId,
            policePhoneId = policePhoneId,
            closedAt = closedAtMillis
        )
        searchRecordingStateDao.deleteByIncidentId(incidentId)
        outboxDao.rejectPostCloseRows(incidentId, policePhoneId)
        val lastSend = closeDrainReplay.flushPending(policePhoneId = policePhoneId, incidentId = incidentId)
        if (lastSend.shouldRetry) {
            scheduleReplay(OutboxReplayWorkRequest(incidentId, policePhoneId, apiBaseUrl))
        }
        outboxDao.rejectPostCloseRows(incidentId, policePhoneId)
        return purgeIncidentLocalSync(
            incidentId = incidentId,
            purgeRunId = purgeRunId,
            closedAt = closedAt,
            purgeDeadlineTs = closedAt
        )
    }

    private suspend fun recordIncidentClosure(
        incidentId: String,
        policePhoneId: String,
        closedAtMillis: Long,
        purgeRunId: String
    ) {
        val closureKey = "incident-closure:$incidentId:$policePhoneId"
        val operationKey = "$closureKey:$purgeRunId"
        outboxDao.upsert(
            OutboxEntity(
                outboxId = stableUuid("outbox:$operationKey"),
                operationId = stableUuid(operationKey),
                incidentId = incidentId,
                opId = null,
                policePhoneId = policePhoneId,
                dependencyGroup = DependencyGroup.SESSION.name,
                parentOperationId = null,
                sequence = Long.MAX_VALUE,
                requestMethod = "EVENT",
                requestPath = LOCAL_INCIDENT_CLOSED_PATH,
                payloadJson = "{}",
                requestBodyHash = "incident-closed:$closedAtMillis",
                idempotencyKey = closureKey,
                idempotencyStatus = OutboxStatus.PURGED.name,
                localMirrorStatus = HarnessSyncStatus.PURGED.name,
                attemptCount = 0,
                firstAttemptAt = null,
                nextAttemptAt = null,
                clientRequestedAt = closedAtMillis,
                clockOffsetMs = 0L,
                clockSyncedAt = closedAtMillis,
                serverAckTs = closedAtMillis,
                incidentClosedAt = closedAtMillis,
                lastError = null
            )
        )
    }

    private fun stableUuid(value: String): String = UUID.nameUUIDFromBytes(value.toByteArray(Charsets.UTF_8)).toString()

    private suspend fun retainedRowsForIncident(incidentId: String): List<LocalSyncRetainedRow> =
        outboxDao.findByIncidentId(incidentId)
            .filter { row ->
                row.idempotencyStatus in setOf(
                    OutboxStatus.PENDING.name,
                    OutboxStatus.SENDING.name,
                    OutboxStatus.FAILED_RETRYABLE.name,
                    OutboxStatus.FAILED_FINAL.name
                )
            }
            .map { row ->
                LocalSyncRetainedRow(
                    outboxId = row.outboxId,
                    operationId = row.operationId,
                    incidentId = row.incidentId,
                    idempotencyStatus = row.idempotencyStatus,
                    localPurgeState = "LOCAL_DELETE_PENDING",
                    retentionAccountingState = "WAITING_FOR_SYNC"
                )
            }

    private fun cleanupSteps(hasRetainedRows: Boolean): List<LocalSyncCleanupStep> {
        val steps = mutableListOf(
            LocalSyncCleanupStep("ACKED_LOCAL_SYNC_CLEANUP")
        )
        if (hasRetainedRows) {
            steps += LocalSyncCleanupStep("RETAINED_ROWS_WAITING_FOR_SYNC")
        }
        steps += LocalSyncCleanupStep("PACKAGE_CLEANUP_AFTER_ACKED_LOCAL_SYNC")
        steps += LocalSyncCleanupStep("MISSING_PERSON_CLEANUP_AFTER_ACKED_LOCAL_SYNC")
        return steps
    }
}

enum class SendResult {
    ACKED,
    RETRYABLE_FAILURE,
    FINAL_FAILURE
}

fun interface OutboxSender {
    suspend fun send(row: OutboxEntity): SendResult

    fun retryableFailureErrorCode(): String? = null

    fun retryAfterDelayMs(): Long? = null

    fun finalFailureErrorCode(): String? = null
}

// 작성 계정의 토큰으로 만든 sender다. 토큰이 없거나 지금 갱신할 수 없으면 그 계정의 기록은 outbox에 남는다.
sealed interface AuthorOutboxSender {
    data class Ready(val sender: OutboxSender) : AuthorOutboxSender

    // 그 계정으로 다시 로그인할 때까지 기록은 outbox에 남는다.
    data object NoToken : AuthorOutboxSender

    // 통신이 돌아오면 기록이 다시 전송된다.
    data object TokenUnavailable : AuthorOutboxSender
}

object NoopOutboxSender : OutboxSender {
    override suspend fun send(row: OutboxEntity): SendResult = SendResult.ACKED
}
