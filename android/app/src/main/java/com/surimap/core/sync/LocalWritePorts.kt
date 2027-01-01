package com.surimap.core.sync

fun interface SyncClient {
    suspend fun enqueue(writeOperation: LocalWriteOperation): EnqueueResult
}

data class OutboxReplayResult(
    val attemptedCount: Int = 0,
    val ackedCount: Int = 0,
    val retryableFailureCount: Int = 0,
    val accessRepairRequiredCount: Int = 0,
    val finalFailureCount: Int = 0,
    // 작성 계정의 토큰을 통신 문제로 갱신하지 못해 보내지 않은 기록 수다.
    val waitingForAccessTokenCount: Int = 0,
    val waitingForNextAttemptCount: Int = 0
) {
    val shouldRetry: Boolean
        get() = retryableFailureCount > 0 || waitingForAccessTokenCount > 0 || waitingForNextAttemptCount > 0
}

interface OutboxReplay {
    suspend fun flushPending(policePhoneId: String, incidentId: String): OutboxReplayResult
}

enum class OutboxRequeueResult {
    REQUEUED,
    INCIDENT_CLOSED,
    CLOCK_RESYNC_REQUIRED,
    NOT_RETRYABLE
}

interface OutboxRequeue {
    suspend fun requeue(
        operationId: String,
        reason: String,
        calibration: ClockSyncSnapshot? = null
    ): OutboxRequeueResult
}

interface LocalSyncPurgeHook {
    suspend fun purgeIncidentLocalSync(
        incidentId: String,
        purgeRunId: String,
        closedAt: String,
        purgeDeadlineTs: String
    ): LocalSyncPurgeResult

    suspend fun handleIncidentClosed(
        incidentId: String,
        policePhoneId: String,
        closedAt: String,
        purgeRunId: String
    ): LocalSyncPurgeResult
}

data class LocalSyncPurgeResult(
    val status: String,
    val purgedCount: Int,
    val retainedCount: Int,
    val retainedRows: List<LocalSyncRetainedRow>,
    val orderedCleanupSteps: List<LocalSyncCleanupStep>,
    val errorCode: String? = null,
    val hasDeletedRecords: Boolean = false
) {
    val hasUnsavedRecords: Boolean
        get() = retainedCount > 0 || hasDeletedRecords || status == "FAILED_RETRYABLE"

    val hasOnlyRecordsToSend: Boolean
        get() = retainedRows.isNotEmpty() &&
            !hasDeletedRecords &&
            retainedRows.none { it.idempotencyStatus == OutboxStatus.FAILED_FINAL.name }
}

data class LocalSyncRetainedRow(
    val outboxId: String,
    val operationId: String,
    val incidentId: String?,
    val idempotencyStatus: String,
    val localPurgeState: String,
    val retentionAccountingState: String
)

data class LocalSyncCleanupStep(val code: String)
