package com.surimap.feature.handover.data

import com.surimap.core.operationalperiod.CreateHandoverMemoCommand
import com.surimap.core.operationalperiod.HandoverMemoRepository
import com.surimap.core.sync.EnqueueResult
import com.surimap.core.sync.HarnessSyncStatus
import com.surimap.core.sync.OutboxSequence
import com.surimap.core.sync.OutboxStatus
import com.surimap.core.sync.SyncClient
import java.time.Instant
import java.util.UUID

data class HandoverWriteContext(
    val incidentId: String?,
    val opId: String?,
    val dutyShiftId: String?,
    val policePhoneId: String?,
    val accountId: String? = null
)

data class HandoverMemoInput(val memoTargetType: String?, val memoTargetId: String?, val content: String?)

sealed interface HandoverWriteResult {
    data object Blocked : HandoverWriteResult

    data class Rejected(val failedOutboxId: String) : HandoverWriteResult

    data class Enqueued(val operationId: String, val outboxId: String, val syncStatus: HarnessSyncStatus) :
        HandoverWriteResult
}

class HandoverMemoLocalRecorder(
    syncClient: SyncClient,
    private val now: () -> Instant = { Instant.now() },
    private val clockOffsetMs: () -> Long? = { 0L },
    private val clockSyncedAt: () -> Instant? = { now() },
    private val sequenceSource: () -> Long = OutboxSequence::next,
    private val idFactory: (String) -> String = { _ -> UUID.randomUUID().toString() }
) {
    private val repository = HandoverMemoRepository(syncClient = syncClient)

    suspend fun createMemo(context: HandoverWriteContext, input: HandoverMemoInput): HandoverWriteResult {
        val valid = context.valid() ?: return HandoverWriteResult.Blocked
        val targetType = input.memoTargetType?.takeIf(String::isNotBlank) ?: return HandoverWriteResult.Blocked
        if (targetType !in SUPPORTED_TARGET_TYPES) {
            return HandoverWriteResult.Blocked
        }
        val content = input.content?.trim()?.takeIf(String::isNotBlank) ?: return HandoverWriteResult.Blocked
        val operationId = idFactory("op-handover-memo")
        val clientTs = now()
        val result =
            repository.createHandoverMemo(
                CreateHandoverMemoCommand(
                    operationId = operationId,
                    incidentId = valid.incidentId,
                    opId = valid.opId,
                    policePhoneId = valid.policePhoneId,
                    idempotencyKey = "idem-$operationId",
                    sequence = sequenceSource(),
                    memoTargetType = targetType,
                    memoTargetId = input.memoTargetId?.takeIf(String::isNotBlank),
                    content = content,
                    clientTs = clientTs,
                    clockOffsetMs = clockOffsetMs(),
                    clockSyncedAt = clockSyncedAt(),
                    accountId = valid.accountId
                )
            )
        return result.toWriteResult()
    }

    private fun HandoverWriteContext.valid(): RequiredHandoverWriteContext? {
        val incidentId = incidentId?.takeIf(String::isNotBlank) ?: return null
        val opId = opId?.takeIf(String::isNotBlank) ?: return null
        val policePhoneId = policePhoneId?.takeIf(String::isNotBlank) ?: return null
        val accountId = accountId?.takeIf(String::isNotBlank) ?: return null
        return RequiredHandoverWriteContext(
            incidentId = incidentId,
            opId = opId,
            policePhoneId = policePhoneId,
            accountId = accountId
        )
    }

    private fun EnqueueResult.toWriteResult(): HandoverWriteResult = if (status == OutboxStatus.FAILED_FINAL) {
        HandoverWriteResult.Rejected(outboxId)
    } else {
        HandoverWriteResult.Enqueued(operationId, outboxId, harnessStatus)
    }

    private data class RequiredHandoverWriteContext(
        val incidentId: String,
        val opId: String,
        val policePhoneId: String,
        val accountId: String
    )

    private companion object {
        val SUPPORTED_TARGET_TYPES =
            setOf(
                "OPERATIONAL_PERIOD",
                "DUTY_SHIFT",
                "SEARCH_PATH",
                "SEARCH_AREA",
                "MARKER"
            )
    }
}
