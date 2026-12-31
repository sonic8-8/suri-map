package com.surimap.feature.marker.data

import android.content.Context
import com.surimap.core.database.MarkerPhotoUploadDao
import com.surimap.core.database.MarkerPhotoUploadEntity
import com.surimap.core.database.MarkerPhotoUploadPurpose
import com.surimap.core.database.MarkerPhotoUploadStatus
import com.surimap.core.database.MarkerPhotoUploadWithOutbox
import com.surimap.core.database.SuriMapDatabaseProvider
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

private const val MAX_PHOTO_BYTES = 10_485_760L

data class MarkerPhotoUploadPayload(
    val markerId: String?,
    val contentType: String?,
    val bytes: ByteArray,
    val width: Int? = null,
    val height: Int? = null
) {
    val sizeBytes: Long
        get() = bytes.size.toLong()
}

internal fun newMarkerPhotoUploadUrlKey(): String = "idem-${UUID.randomUUID()}"

class MarkerPhotoUploadStore(private val photoDir: File, private val dao: MarkerPhotoUploadDao) {
    constructor(context: Context) : this(
        photoDir = File(context.filesDir, "marker-photo-uploads"),
        dao = SuriMapDatabaseProvider.database(context).markerPhotoUploadDao()
    )

    suspend fun save(
        context: MarkerWriteContext,
        purpose: MarkerPhotoUploadPurpose,
        payload: MarkerPhotoUploadPayload
    ): MarkerPhotoUploadEntity? {
        if (payload.sizeBytes !in 1..MAX_PHOTO_BYTES) {
            return null
        }
        val uploadId = UUID.randomUUID().toString()
        val file = File(photoDir, uploadId)
        val upload =
            MarkerPhotoUploadEntity(
                uploadId = uploadId,
                purpose = purpose.name,
                markerId = payload.markerId?.takeIf(String::isNotBlank) ?: return null,
                incidentId = context.incidentId?.takeIf(String::isNotBlank) ?: return null,
                opId = context.opId?.takeIf(String::isNotBlank) ?: return null,
                policePhoneId = context.policePhoneId?.takeIf(String::isNotBlank) ?: return null,
                authorAccountId = context.accountId?.takeIf(String::isNotBlank) ?: return null,
                filePath = file.path,
                contentType = payload.contentType?.takeIf(String::isNotBlank) ?: return null,
                sizeBytes = payload.sizeBytes,
                width = payload.width,
                height = payload.height,
                uploadUrlKey = newMarkerPhotoUploadUrlKey(),
                status = MarkerPhotoUploadStatus.PENDING.name,
                createdAtMillis = System.currentTimeMillis()
            )
        try {
            withContext(Dispatchers.IO) {
                photoDir.mkdirs()
                file.writeBytes(payload.bytes)
            }
        } catch (_: IOException) {
            file.delete()
            return null
        }
        dao.insert(upload)
        return upload
    }

    fun observe(
        markerId: String,
        accountId: String,
        purpose: MarkerPhotoUploadPurpose
    ): Flow<List<MarkerPhotoUploadWithOutbox>> = dao.observeByMarker(markerId, accountId, purpose.name)

    // 같은 업로드 작업을 처음부터 다시 한다. 앞서 받은 업로드 주소는 만료됐을 수 있어 새로 받는다.
    suspend fun restart(uploadId: String, markerId: String, opId: String) {
        dao.restart(uploadId, markerId, opId, newMarkerPhotoUploadUrlKey())
    }

    suspend fun unfinishedAttachments(incidentId: String, accountId: String): List<MarkerPhotoUploadEntity> =
        dao.findUnfinishedAttachments(incidentId, accountId)

    fun observeUnsavedMarkerPhotos(
        incidentId: String,
        accountId: String,
        draftMarkerId: String
    ): Flow<List<MarkerPhotoUploadEntity>> = dao.observeUnsavedMarkerPhotos(incidentId, accountId, draftMarkerId)

    suspend fun discardCreatePhotos(markerId: String) = delete(dao.findCreatePhotos(markerId))

    suspend fun deleteAcked() = delete(dao.findAcked())

    suspend fun deleteWithRecord(outboxId: String, deleteRecord: suspend () -> Boolean): Boolean =
        withContext(NonCancellable) {
            val photos = dao.findByOutboxId(outboxId)
            val recordDeleted = deleteRecord()
            if (recordDeleted) {
                delete(photos)
            }
            recordDeleted
        }

    // 파일을 먼저 지운다. 지우지 못한 파일의 행은 남아서 다음에 다시 지운다.
    private suspend fun delete(uploads: List<MarkerPhotoUploadEntity>) {
        uploads.forEach { upload ->
            val deleted =
                withContext(Dispatchers.IO) {
                    val file = File(upload.filePath)
                    file.delete() || !file.exists()
                }
            if (deleted) {
                dao.deleteById(upload.uploadId)
            }
        }
    }
}
