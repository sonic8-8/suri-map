package com.surimap.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class MarkerPhotoUploadPurpose {
    // 새 마커를 저장할 때 함께 등록할 사진이다.
    CREATE,

    // 서버에 있는 마커에 추가할 사진이다.
    ATTACH
}

enum class MarkerPhotoUploadStatus {
    PENDING,
    UPLOADED,
    FAILED
}

@Entity(
    tableName = "marker_photo_upload",
    indices = [Index(value = ["marker_id"], name = "idx_marker_photo_upload_marker")]
)
data class MarkerPhotoUploadEntity(
    @PrimaryKey
    @ColumnInfo(name = "upload_id")
    val uploadId: String,
    val purpose: String,
    @ColumnInfo(name = "marker_id")
    val markerId: String,
    @ColumnInfo(name = "incident_id")
    val incidentId: String,
    @ColumnInfo(name = "op_id")
    val opId: String,
    @ColumnInfo(name = "police_phone_id")
    val policePhoneId: String,
    @ColumnInfo(name = "author_account_id")
    val authorAccountId: String,
    @ColumnInfo(name = "file_path")
    val filePath: String,
    @ColumnInfo(name = "content_type")
    val contentType: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    val width: Int? = null,
    val height: Int? = null,
    // 업로드 주소 요청의 멱등 키다. 받은 업로드 주소를 더 쓸 수 없을 때만 새 키로 바뀐다.
    @ColumnInfo(name = "upload_url_key")
    val uploadUrlKey: String,
    val status: String,
    @ColumnInfo(name = "photo_id")
    val photoId: String? = null,
    // 사진 첨부 요청의 outbox 행이다. 마커와 함께 등록할 사진은 local_marker의 outbox 행으로 확인하므로 비어 있다.
    @ColumnInfo(name = "outbox_id")
    val outboxId: String? = null,
    @ColumnInfo(name = "created_at_millis")
    val createdAtMillis: Long
)
