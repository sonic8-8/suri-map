package com.surimap.core.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class MarkerPhotoUploadWithOutbox(
    @Embedded
    val upload: MarkerPhotoUploadEntity,
    @ColumnInfo(name = "outbox_status")
    val outboxStatus: String?
)

@Dao
interface MarkerPhotoUploadDao {
    @Insert
    suspend fun insert(entity: MarkerPhotoUploadEntity)

    @Query("SELECT * FROM marker_photo_upload WHERE upload_id = :uploadId")
    suspend fun findById(uploadId: String): MarkerPhotoUploadEntity?

    // 사진마다 자기 첨부 요청의 outbox 상태만 함께 읽는다.
    @Query(
        """
        SELECT marker_photo_upload.*, android_outbox_row.idempotency_status AS outbox_status
        FROM marker_photo_upload
        LEFT JOIN android_outbox_row ON android_outbox_row.outbox_id = marker_photo_upload.outbox_id
        WHERE marker_photo_upload.marker_id = :markerId
          AND marker_photo_upload.author_account_id = :accountId
          AND marker_photo_upload.purpose = :purpose
        ORDER BY marker_photo_upload.created_at_millis ASC, marker_photo_upload.upload_id ASC
        """
    )
    fun observeByMarker(markerId: String, accountId: String, purpose: String): Flow<List<MarkerPhotoUploadWithOutbox>>

    @Query(
        """
        SELECT * FROM marker_photo_upload
        WHERE incident_id = :incidentId
          AND author_account_id = :accountId
          AND purpose = 'ATTACH'
          AND outbox_id IS NULL
          AND status != 'FAILED'
        """
    )
    suspend fun findUnfinishedAttachments(incidentId: String, accountId: String): List<MarkerPhotoUploadEntity>

    // 지금 작성 중인 마커가 아니라, 저장하지 못한 이전 마커에 남은 사진이다.
    @Query(
        """
        SELECT * FROM marker_photo_upload
        WHERE incident_id = :incidentId
          AND author_account_id = :accountId
          AND purpose = 'CREATE'
          AND marker_id != :draftMarkerId
          AND marker_id NOT IN (SELECT local_marker_id FROM local_marker)
        ORDER BY created_at_millis ASC, upload_id ASC
        """
    )
    fun observeUnsavedMarkerPhotos(
        incidentId: String,
        accountId: String,
        draftMarkerId: String
    ): Flow<List<MarkerPhotoUploadEntity>>

    @Query("SELECT * FROM marker_photo_upload WHERE marker_id = :markerId AND purpose = 'CREATE'")
    suspend fun findCreatePhotos(markerId: String): List<MarkerPhotoUploadEntity>

    @Query(
        """
        SELECT * FROM marker_photo_upload
        WHERE outbox_id IN (
            SELECT outbox_id FROM android_outbox_row WHERE idempotency_status IN ('ACKED', 'PURGED')
          )
          OR (
            purpose = 'CREATE'
            AND marker_id IN (
              SELECT local_marker.local_marker_id FROM local_marker
              INNER JOIN android_outbox_row ON android_outbox_row.outbox_id = local_marker.outbox_id
              WHERE android_outbox_row.idempotency_status IN ('ACKED', 'PURGED')
            )
          )
        """
    )
    suspend fun findAcked(): List<MarkerPhotoUploadEntity>

    @Query(
        """
        SELECT * FROM marker_photo_upload
        WHERE outbox_id = :outboxId
          OR (
            purpose = 'CREATE'
            AND marker_id IN (SELECT local_marker_id FROM local_marker WHERE outbox_id = :outboxId)
          )
        """
    )
    suspend fun findByOutboxId(outboxId: String): List<MarkerPhotoUploadEntity>

    // 사용자가 재시도해 키가 바뀌었으면 앞선 실행의 결과는 저장되지 않는다.
    @Query(
        """
        UPDATE marker_photo_upload
        SET status = :status, photo_id = :photoId
        WHERE upload_id = :uploadId AND upload_url_key = :uploadUrlKey
        """
    )
    suspend fun saveResult(uploadId: String, uploadUrlKey: String, status: String, photoId: String?): Int

    @Query(
        """
        UPDATE marker_photo_upload
        SET outbox_id = :outboxId
        WHERE upload_id = :uploadId AND upload_url_key = :uploadUrlKey
        """
    )
    suspend fun linkAttachRequest(uploadId: String, uploadUrlKey: String, outboxId: String): Int

    @Query(
        """
        UPDATE marker_photo_upload
        SET upload_url_key = :newKey
        WHERE upload_id = :uploadId AND upload_url_key = :currentKey
        """
    )
    suspend fun replaceUploadUrlKey(uploadId: String, currentKey: String, newKey: String): Int

    @Query(
        """
        UPDATE marker_photo_upload
        SET marker_id = :markerId,
            op_id = :opId,
            upload_url_key = :uploadUrlKey,
            status = 'PENDING',
            photo_id = NULL,
            outbox_id = NULL
        WHERE upload_id = :uploadId
        """
    )
    suspend fun restart(uploadId: String, markerId: String, opId: String, uploadUrlKey: String): Int

    @Query("DELETE FROM marker_photo_upload WHERE upload_id = :uploadId")
    suspend fun deleteById(uploadId: String): Int
}
