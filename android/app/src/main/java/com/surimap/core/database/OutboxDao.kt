package com.surimap.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

// 화면에 보이는 outbox 행의 조건이다. 작성 계정이 없는 옛 행은 누구의 기록인지 알 수 없어서 로그인한 사람에게 보인다.
internal const val OUTBOX_ROW_VISIBLE_TO_ACCOUNT = """
          (
            android_outbox_row.author_account_id = :accountId
            OR android_outbox_row.author_account_id IS NULL
          )
"""

@Dao
interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: OutboxEntity)

    @Query("SELECT * FROM android_outbox_row WHERE outbox_id = :outboxId")
    suspend fun findById(outboxId: String): OutboxEntity?

    @Query("SELECT * FROM android_outbox_row WHERE outbox_id = :outboxId")
    fun observeById(outboxId: String): Flow<OutboxEntity?>

    @Query("SELECT * FROM android_outbox_row WHERE idempotency_key = :idempotencyKey LIMIT 1")
    suspend fun findByIdempotencyKey(idempotencyKey: String): OutboxEntity?

    @Query("SELECT COUNT(*) FROM android_outbox_row WHERE idempotency_key = :idempotencyKey")
    suspend fun countByIdempotencyKey(idempotencyKey: String): Int

    @Query(
        """
        SELECT * FROM android_outbox_row
        WHERE incident_id = :incidentId
          AND police_phone_id = :policePhoneId
          AND idempotency_status IN ('PENDING', 'FAILED_RETRYABLE')
          AND local_mirror_status IN ('PENDING_SEND', 'FAILED')
          AND NOT (
            idempotency_status = 'FAILED_RETRYABLE'
            AND last_error IN ('police_phone_required', 'http_401')
          )
          AND (
            (
              incident_closed_at IS NULL
              AND (next_attempt_at IS NULL OR next_attempt_at <= :now)
              AND clock_synced_at > 0
              AND client_requested_at - clock_synced_at <= :maxClockSyncAgeMs
            )
            OR (
              incident_closed_at IS NOT NULL
              AND client_requested_at <= incident_closed_at
              AND next_attempt_at IS NOT NULL
              AND next_attempt_at <= :now
            )
          )
        ORDER BY sequence ASC
        """
    )
    suspend fun findReplayCandidates(
        incidentId: String,
        policePhoneId: String,
        now: Long,
        maxClockSyncAgeMs: Long
    ): List<OutboxEntity>

    @Query(
        """
        UPDATE android_outbox_row
        SET idempotency_status = 'PENDING',
            local_mirror_status = 'PENDING_SEND',
            next_attempt_at = :now
        WHERE incident_id = :incidentId
          AND police_phone_id = :policePhoneId
          AND idempotency_status = 'FAILED_RETRYABLE'
          AND local_mirror_status = 'FAILED'
          AND last_error IN ('police_phone_required', 'http_401')
          AND (
            (
              incident_closed_at IS NULL
              AND clock_synced_at > 0
              AND client_requested_at - clock_synced_at <= :maxClockSyncAgeMs
            )
            OR client_requested_at <= incident_closed_at
          )
        """
    )
    suspend fun requeueAccessRepairRequiredRows(
        incidentId: String,
        policePhoneId: String,
        now: Long,
        maxClockSyncAgeMs: Long
    ): Int

    @Query(
        """
        UPDATE android_outbox_row
        SET idempotency_status = 'FAILED_RETRYABLE',
            local_mirror_status = 'FAILED',
            next_attempt_at = :now,
            last_error = COALESCE(last_error, 'worker_interrupted')
        WHERE incident_id = :incidentId
          AND police_phone_id = :policePhoneId
          AND idempotency_status IN ('SENDING', 'FAILED_RETRYABLE')
          AND local_mirror_status = 'SENDING'
          AND COALESCE(first_attempt_at, client_requested_at) <= :staleBefore
          AND (
            incident_closed_at IS NULL
            OR client_requested_at <= incident_closed_at
          )
        """
    )
    suspend fun requeueStaleSendingRows(incidentId: String, policePhoneId: String, now: Long, staleBefore: Long): Int

    @Query(
        """
        SELECT COUNT(*) FROM android_outbox_row
        WHERE incident_id = :incidentId
          AND police_phone_id = :policePhoneId
          AND (
            (
              idempotency_status IN ('SENDING', 'FAILED_RETRYABLE')
              AND local_mirror_status = 'SENDING'
              AND (incident_closed_at IS NULL OR client_requested_at <= incident_closed_at)
            )
            OR (
              idempotency_status = 'FAILED_RETRYABLE'
              AND local_mirror_status = 'FAILED'
              AND last_error NOT IN ('police_phone_required', 'http_401')
              AND next_attempt_at > :now
              AND (
                (
                  incident_closed_at IS NULL
                  AND clock_synced_at > 0
                  AND client_requested_at - clock_synced_at <= :maxClockSyncAgeMs
                )
                OR client_requested_at <= incident_closed_at
              )
            )
          )
        """
    )
    suspend fun countRowsWaitingForNextAttempt(
        incidentId: String,
        policePhoneId: String,
        now: Long,
        maxClockSyncAgeMs: Long
    ): Int

    @Query(
        """
        UPDATE android_outbox_row
        SET idempotency_status = :sendingStatus,
            local_mirror_status = 'SENDING',
            first_attempt_at = COALESCE(first_attempt_at, :now),
            next_attempt_at = NULL,
            attempt_count = attempt_count + 1
        WHERE outbox_id = :outboxId
          AND idempotency_status = :readStatus
          AND attempt_count = :readAttemptCount
        """
    )
    suspend fun startSendingIfUnchanged(
        outboxId: String,
        readStatus: String,
        readAttemptCount: Int,
        sendingStatus: String,
        now: Long
    ): Int

    @Query(
        """
        UPDATE android_outbox_row
        SET idempotency_status = :status,
            local_mirror_status = :localMirrorStatus,
            next_attempt_at = :nextAttemptAt,
            server_ack_ts = :serverAckTs,
            last_error = :lastError,
            clock_offset_ms = COALESCE(:clockOffsetMs, clock_offset_ms),
            clock_synced_at = COALESCE(:clockSyncedAt, clock_synced_at)
        WHERE outbox_id = :outboxId
          AND idempotency_status IN (:replaceableStatuses)
        """
    )
    suspend fun updateDeliveryState(
        outboxId: String,
        status: String,
        localMirrorStatus: String,
        nextAttemptAt: Long?,
        serverAckTs: Long?,
        lastError: String?,
        replaceableStatuses: List<String>,
        clockOffsetMs: Long? = null,
        clockSyncedAt: Long? = null
    ): Int

    @Query(
        """
        SELECT COUNT(*) FROM android_outbox_row
        WHERE incident_id = :incidentId
          AND police_phone_id = :policePhoneId
          AND (:opId IS NULL OR op_id = :opId)
          AND author_account_id IS :authorAccountId
          AND sequence < :sequence
          AND dependency_group IN ('PATH', 'MARKER', 'PHOTO', 'HANDOVER_MEMO')
          AND idempotency_status NOT IN ('ACKED', 'FAILED_FINAL', 'PURGED')
        """
    )
    suspend fun countUnresolvedLowerSequenceSourceRows(
        incidentId: String,
        policePhoneId: String,
        opId: String?,
        authorAccountId: String?,
        sequence: Long
    ): Int

    @Query(
        """
        SELECT COUNT(*) FROM android_outbox_row
        WHERE incident_id = :incidentId
          AND (:opId IS NULL OR op_id = :opId)
          AND author_account_id = :authorAccountId
          AND dependency_group = 'DUTY_SHIFT'
          AND incident_closed_at IS NULL
          AND idempotency_status NOT IN ('ACKED', 'FAILED_FINAL', 'PURGED')
        """
    )
    suspend fun countUnresolvedDutyShiftRows(incidentId: String, opId: String?, authorAccountId: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM android_outbox_row
        WHERE incident_id = :incidentId
          AND police_phone_id = :policePhoneId
          AND (:opId IS NULL OR op_id = :opId)
          AND author_account_id IS :authorAccountId
          AND sequence < :sequence
          AND dependency_group = 'DUTY_SHIFT'
          AND idempotency_status NOT IN ('ACKED', 'FAILED_FINAL', 'PURGED')
        """
    )
    suspend fun countUnresolvedLowerSequenceDutyShiftRows(
        incidentId: String,
        policePhoneId: String,
        opId: String?,
        authorAccountId: String?,
        sequence: Long
    ): Int

    // 미전송 기록은 서버 반영을 확인받지 못한 기록이다. 최종 실패한 기록도 미전송 기록에 든다.
    // 아직 첨부 요청을 만들지 못한 사진도 작성 계정의 토큰으로 올려야 하므로 함께 센다.
    @Query(
        """
        SELECT
          (
            SELECT COUNT(*) FROM android_outbox_row
            WHERE author_account_id = :authorAccountId
              AND idempotency_status IN ('PENDING', 'SENDING', 'FAILED_RETRYABLE', 'FAILED_FINAL')
          ) + (
            SELECT COUNT(*) FROM marker_photo_upload
            WHERE author_account_id = :authorAccountId
              AND purpose = 'ATTACH'
              AND outbox_id IS NULL
          )
        """
    )
    suspend fun countUnsentRowsByAuthor(authorAccountId: String): Int

    @Query(
        """
        SELECT DISTINCT incident_id, police_phone_id FROM android_outbox_row
        WHERE author_account_id = :authorAccountId
          AND incident_id IS NOT NULL
          AND idempotency_status IN ('PENDING', 'SENDING', 'FAILED_RETRYABLE')
        """
    )
    suspend fun findReplayTargetsByAuthor(authorAccountId: String): List<OutboxReplayTarget>

    @Query("SELECT * FROM android_outbox_row WHERE client_operation_id = :operationId LIMIT 1")
    suspend fun findByOperationId(operationId: String): OutboxEntity?

    @Query("SELECT COUNT(*) FROM android_outbox_row WHERE idempotency_status = :status")
    suspend fun countByStatus(status: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM android_outbox_row
        WHERE incident_id = :incidentId
          AND (
            (request_method = 'POST' AND request_path = '/api/search-paths')
            OR (request_method = 'PATCH' AND request_path LIKE '/api/search-paths/%')
          )
          AND idempotency_status NOT IN ('ACKED', 'PURGED')
        """
    )
    suspend fun countUnresolvedSearchPathLifecycleRequests(incidentId: String): Int

    @Query(
        """
        UPDATE local_marker
        SET sync_status = :syncStatus,
            updated_at_millis = :updatedAtMillis
        WHERE outbox_id = :outboxId
        """
    )
    suspend fun markLocalMarkerSyncStatusByOutboxId(outboxId: String, syncStatus: String, updatedAtMillis: Long): Int

    @Query("DELETE FROM local_write_draft WHERE draftId = :outboxId")
    suspend fun deleteLocalWriteDraftByOutboxId(outboxId: String): Int

    @Query("DELETE FROM local_marker WHERE outbox_id = :outboxId")
    suspend fun deleteLocalMarkerByOutboxId(outboxId: String): Int

    @Query(
        """
        DELETE FROM android_outbox_row
        WHERE outbox_id = :outboxId
          AND idempotency_status IN (:statuses)
        """
    )
    suspend fun deleteRowInStatuses(outboxId: String, statuses: List<String>): Int

    @Transaction
    suspend fun deleteUnsentRecord(outboxId: String, statuses: List<String>, beforeCommit: () -> Unit = {}): Boolean {
        if (deleteRowInStatuses(outboxId, statuses) == 0) {
            return false
        }
        deleteLocalWriteDraftByOutboxId(outboxId)
        deleteLocalMarkerByOutboxId(outboxId)
        beforeCommit()
        return true
    }

    @Query(
        """
        SELECT
          COALESCE(SUM(CASE WHEN idempotency_status IN ('PENDING', 'SENDING') THEN 1 ELSE 0 END), 0)
            AS pending_count,
          COALESCE(SUM(CASE WHEN idempotency_status = 'FAILED_RETRYABLE' THEN 1 ELSE 0 END), 0)
            AS retryable_count,
          COALESCE(SUM(CASE WHEN idempotency_status = 'FAILED_FINAL' THEN 1 ELSE 0 END), 0)
            AS final_failed_count,
          MIN(
            CASE
              WHEN idempotency_status IN ('PENDING', 'SENDING', 'FAILED_RETRYABLE')
              THEN client_requested_at
              ELSE NULL
            END
          ) AS oldest_pending_client_requested_at
        FROM android_outbox_row
        WHERE incident_id = :incidentId
          AND police_phone_id = :policePhoneId
          AND idempotency_status NOT IN ('ACKED', 'PURGED')
          AND $OUTBOX_ROW_VISIBLE_TO_ACCOUNT
        """
    )
    suspend fun statusSummary(incidentId: String, policePhoneId: String, accountId: String?): OutboxStatusSummary

    @Query(
        """
        SELECT
          COALESCE(SUM(CASE WHEN idempotency_status IN ('PENDING', 'SENDING') THEN 1 ELSE 0 END), 0)
            AS pending_count,
          COALESCE(SUM(CASE WHEN idempotency_status = 'FAILED_RETRYABLE' THEN 1 ELSE 0 END), 0)
            AS retryable_count,
          COALESCE(SUM(CASE WHEN idempotency_status = 'FAILED_FINAL' THEN 1 ELSE 0 END), 0)
            AS final_failed_count,
          MIN(
            CASE
              WHEN idempotency_status IN ('PENDING', 'SENDING', 'FAILED_RETRYABLE')
              THEN client_requested_at
              ELSE NULL
            END
          ) AS oldest_pending_client_requested_at
        FROM android_outbox_row
        WHERE incident_id = :incidentId
          AND police_phone_id = :policePhoneId
          AND idempotency_status NOT IN ('ACKED', 'PURGED')
          AND $OUTBOX_ROW_VISIBLE_TO_ACCOUNT
        """
    )
    fun observeStatusSummary(incidentId: String, policePhoneId: String, accountId: String?): Flow<OutboxStatusSummary>

    // 재전송 예약에 쓰는 건수다. 작성 계정과 관계없이 센다.
    @Query(
        """
        SELECT COUNT(*) FROM android_outbox_row
        WHERE incident_id = :incidentId
          AND police_phone_id = :policePhoneId
          AND idempotency_status IN ('PENDING', 'SENDING', 'FAILED_RETRYABLE')
        """
    )
    fun observeReplayRowCount(incidentId: String, policePhoneId: String): Flow<Int>

    @Query(
        """
        SELECT * FROM android_outbox_row
        WHERE incident_id = :incidentId
        ORDER BY sequence ASC, outbox_id ASC
        """
    )
    suspend fun findByIncidentId(incidentId: String): List<OutboxEntity>

    @Query(
        """
        SELECT * FROM android_outbox_row
        WHERE incident_id = :incidentId
          AND $OUTBOX_ROW_VISIBLE_TO_ACCOUNT
        ORDER BY sequence ASC, outbox_id ASC
        """
    )
    suspend fun findVisibleByIncidentId(incidentId: String, accountId: String?): List<OutboxEntity>

    @Query(
        """
        SELECT * FROM android_outbox_row
        WHERE incident_id = :incidentId
          AND idempotency_status IN ('ACKED', 'PURGED')
          AND request_path != '/_local/incident-closed'
        ORDER BY sequence ASC, outbox_id ASC
        """
    )
    suspend fun findPurgeAccountingRowsByIncidentId(incidentId: String): List<OutboxEntity>

    @Query(
        """
        SELECT MAX(incident_closed_at) FROM android_outbox_row
        WHERE incident_id = :incidentId
          AND police_phone_id = :policePhoneId
          AND incident_closed_at IS NOT NULL
        """
    )
    suspend fun findIncidentClosedAt(incidentId: String, policePhoneId: String): Long?

    @Query(
        """
        UPDATE android_outbox_row
        SET idempotency_status = 'PURGED',
            local_mirror_status = 'PURGED'
        WHERE outbox_id = :outboxId
          AND idempotency_status = 'ACKED'
        """
    )
    suspend fun markAckedPurged(outboxId: String): Int

    @Query(
        """
        UPDATE android_outbox_row
        SET incident_closed_at = :closedAt
        WHERE incident_id = :incidentId
          AND police_phone_id = :policePhoneId
          AND idempotency_status != 'PURGED'
        """
    )
    suspend fun markIncidentClosed(incidentId: String, policePhoneId: String, closedAt: Long): Int

    @Query(
        """
        UPDATE android_outbox_row
        SET idempotency_status = 'FAILED_FINAL',
            local_mirror_status = 'FAILED',
            next_attempt_at = NULL,
            last_error = 'post_close_requeue_rejected'
        WHERE incident_id = :incidentId
          AND police_phone_id = :policePhoneId
          AND incident_closed_at IS NOT NULL
          AND client_requested_at > incident_closed_at
          AND idempotency_status IN ('PENDING', 'SENDING', 'FAILED_RETRYABLE')
        """
    )
    suspend fun rejectPostCloseRows(incidentId: String, policePhoneId: String): Int
}
