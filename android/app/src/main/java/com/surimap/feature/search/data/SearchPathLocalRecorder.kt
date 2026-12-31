package com.surimap.feature.search.data

import com.surimap.core.path.AppendPathBatchCommand
import com.surimap.core.path.PatchSearchPathCommand
import com.surimap.core.path.PathPoint
import com.surimap.core.path.SearchPathLifecycleAction
import com.surimap.core.path.SearchPathRepository
import com.surimap.core.path.StartSearchPathCommand
import com.surimap.core.sync.EnqueueResult
import com.surimap.core.sync.HarnessSyncStatus
import com.surimap.core.sync.OutboxSequence
import com.surimap.core.sync.OutboxStatus
import com.surimap.core.sync.SyncClient
import java.time.Instant
import java.util.UUID

data class SearchPathWriteContext(
    val incidentId: String?,
    val opId: String?,
    val accountId: String?,
    val policePhoneId: String?
)

sealed interface SearchPathWriteResult {
    data object Blocked : SearchPathWriteResult

    data class Rejected(val failedOutboxId: String) : SearchPathWriteResult

    data class Enqueued(
        val operationId: String,
        val outboxId: String,
        val syncStatus: HarnessSyncStatus,
        val entityId: String
    ) : SearchPathWriteResult
}

internal fun EnqueueResult.toSearchPathWriteResult(entityId: String): SearchPathWriteResult =
    if (status == OutboxStatus.FAILED_FINAL) {
        SearchPathWriteResult.Rejected(outboxId)
    } else {
        SearchPathWriteResult.Enqueued(operationId, outboxId, harnessStatus, entityId)
    }

class SearchPathLocalRecorder(
    syncClient: SyncClient,
    private val now: () -> Instant = { Instant.now() },
    private val clockOffsetMs: () -> Long? = { 0L },
    private val clockSyncedAt: () -> Instant? = { now() },
    private val sequenceSource: () -> Long = OutboxSequence::next,
    private val idFactory: (String) -> String = { _ -> UUID.randomUUID().toString() }
) {
    private val repository = SearchPathRepository(syncClient = syncClient)

    suspend fun start(context: SearchPathWriteContext): SearchPathWriteResult =
        startAt(context = context, clientTs = now())

    private suspend fun startAt(context: SearchPathWriteContext, clientTs: Instant): SearchPathWriteResult {
        val valid = context.valid() ?: return SearchPathWriteResult.Blocked
        val operationId = idFactory("op-path-start")
        val searchPathId = idFactory("path")
        val result =
            repository.startSearchPath(
                StartSearchPathCommand(
                    operationId = operationId,
                    searchPathId = searchPathId,
                    incidentId = valid.incidentId,
                    opId = valid.opId,
                    accountId = valid.accountId,
                    policePhoneId = valid.policePhoneId,
                    idempotencyKey = "idem-$operationId",
                    sequence = sequenceSource(),
                    clientTs = clientTs,
                    clockOffsetMs = clockOffsetMs(),
                    clockSyncedAt = clockSyncedAt()
                )
            )
        return result.toSearchPathWriteResult(entityId = searchPathId)
    }

    suspend fun appendBatch(
        context: SearchPathWriteContext,
        searchPathId: String?,
        points: List<PathPoint>
    ): SearchPathWriteResult {
        val valid = context.valid() ?: return SearchPathWriteResult.Blocked
        val pathId = searchPathId?.takeIf(String::isNotBlank) ?: return SearchPathWriteResult.Blocked
        if (points.size < MIN_BATCH_POINTS || points.size > MAX_BATCH_POINTS) {
            return SearchPathWriteResult.Blocked
        }
        val operationId = idFactory("op-path-batch")
        val result =
            repository.appendPathBatch(
                AppendPathBatchCommand(
                    operationId = operationId,
                    incidentId = valid.incidentId,
                    opId = valid.opId,
                    accountId = valid.accountId,
                    searchPathId = pathId,
                    policePhoneId = valid.policePhoneId,
                    idempotencyKey = "idem-$operationId",
                    sequence = sequenceSource(),
                    points = points,
                    clockOffsetMs = clockOffsetMs(),
                    clockSyncedAt = clockSyncedAt()
                )
            )
        return result.toSearchPathWriteResult(entityId = pathId)
    }

    suspend fun end(context: SearchPathWriteContext, searchPathId: String?): SearchPathWriteResult = patchLifecycle(
        context = context,
        searchPathId = searchPathId,
        action = SearchPathLifecycleAction.END,
        operationPrefix = "op-path-end"
    )

    suspend fun pause(context: SearchPathWriteContext, searchPathId: String?): SearchPathWriteResult = patchLifecycle(
        context = context,
        searchPathId = searchPathId,
        action = SearchPathLifecycleAction.PAUSE,
        operationPrefix = "op-path-pause"
    )

    suspend fun resume(context: SearchPathWriteContext, searchPathId: String?): SearchPathWriteResult = patchLifecycle(
        context = context,
        searchPathId = searchPathId,
        action = SearchPathLifecycleAction.RESUME,
        operationPrefix = "op-path-resume"
    )

    private suspend fun patchLifecycle(
        context: SearchPathWriteContext,
        searchPathId: String?,
        action: SearchPathLifecycleAction,
        operationPrefix: String
    ): SearchPathWriteResult = patchLifecycleAt(
        context = context,
        searchPathId = searchPathId,
        action = action,
        operationPrefix = operationPrefix,
        clientTs = now()
    )

    private suspend fun patchLifecycleAt(
        context: SearchPathWriteContext,
        searchPathId: String?,
        action: SearchPathLifecycleAction,
        operationPrefix: String,
        clientTs: Instant
    ): SearchPathWriteResult {
        val valid = context.valid() ?: return SearchPathWriteResult.Blocked
        val pathId = searchPathId?.takeIf(String::isNotBlank) ?: return SearchPathWriteResult.Blocked
        val operationId = idFactory(operationPrefix)
        val result =
            repository.patchSearchPath(
                PatchSearchPathCommand(
                    operationId = operationId,
                    incidentId = valid.incidentId,
                    opId = valid.opId,
                    accountId = valid.accountId,
                    searchPathId = pathId,
                    policePhoneId = valid.policePhoneId,
                    action = action,
                    idempotencyKey = "idem-$operationId",
                    sequence = sequenceSource(),
                    clientTs = clientTs,
                    clockOffsetMs = clockOffsetMs(),
                    clockSyncedAt = clockSyncedAt()
                )
            )
        return result.toSearchPathWriteResult(entityId = pathId)
    }

    private fun SearchPathWriteContext.valid(): RequiredSearchPathContext? {
        val incidentId = incidentId?.takeIf(String::isNotBlank) ?: return null
        val opId = opId?.takeIf(String::isNotBlank) ?: return null
        val accountId = accountId?.takeIf(String::isNotBlank) ?: return null
        val policePhoneId = policePhoneId?.takeIf(String::isNotBlank) ?: return null
        return RequiredSearchPathContext(
            incidentId = incidentId,
            opId = opId,
            accountId = accountId,
            policePhoneId = policePhoneId
        )
    }

    private data class RequiredSearchPathContext(
        val incidentId: String,
        val opId: String,
        val accountId: String,
        val policePhoneId: String
    )

    private companion object {
        const val MIN_BATCH_POINTS = 2
        const val MAX_BATCH_POINTS = 120
    }
}
