package com.surimap.feature.marker.data

import com.surimap.core.auth.AuthorAccessToken
import com.surimap.core.database.MarkerPhotoUploadDao
import com.surimap.core.database.MarkerPhotoUploadEntity
import com.surimap.core.database.MarkerPhotoUploadPurpose
import com.surimap.core.database.MarkerPhotoUploadStatus
import com.surimap.core.database.OutboxDao
import com.surimap.core.network.SuriMapApiClient
import com.surimap.core.network.SuriMapApiRequest
import com.surimap.core.network.SuriMapNetworkException
import com.surimap.core.network.sharedOkHttpClient
import com.surimap.core.sync.SyncClient
import com.surimap.core.sync.jsonInstant
import com.surimap.core.sync.jsonNumber
import com.surimap.core.sync.jsonObject
import com.surimap.core.sync.jsonString
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class MarkerPhotoUploadUrlResponse(val photoId: String, val uploadUrl: URI, val maxSizeBytes: Long?) {
    companion object {
        fun fromJson(body: String?): MarkerPhotoUploadUrlResponse? {
            val json = runCatching { JSONObject(body.orEmpty()) }.getOrNull() ?: return null
            return MarkerPhotoUploadUrlResponse(
                photoId = json.optString("photoId").takeIf(String::isNotBlank) ?: return null,
                uploadUrl = json.optString("uploadUrl").toHttpUri() ?: return null,
                maxSizeBytes = json.optLong("maxSizeBytes").takeIf { json.has("maxSizeBytes") }
            )
        }

        private fun String.toHttpUri(): URI? = runCatching { URI(this) }.getOrNull()
            ?.takeIf { uri -> uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank() }
    }
}

data class ObjectStoragePutRequest(val uploadUrl: URI, val contentType: String, val bytes: ByteArray)

sealed interface ObjectStoragePutResult {
    data object Success : ObjectStoragePutResult

    // 업로드 주소가 만료됐거나 파일 정보와 맞지 않아 새 주소를 받아야 한다.
    data object UrlRejected : ObjectStoragePutResult

    data object Unavailable : ObjectStoragePutResult
}

fun interface ObjectStorageUploader {
    suspend fun put(request: ObjectStoragePutRequest): ObjectStoragePutResult
}

class HttpObjectStorageUploader(private val callFactory: Call.Factory = sharedOkHttpClient) : ObjectStorageUploader {
    override suspend fun put(request: ObjectStoragePutRequest): ObjectStoragePutResult = withContext(Dispatchers.IO) {
        val httpRequest =
            Request.Builder()
                .url(request.uploadUrl.toString())
                .put(request.bytes.toRequestBody(request.contentType.toMediaTypeOrNull()))
                .header("Content-Type", request.contentType)
                .build()
        try {
            callFactory.newCall(httpRequest).execute().use { response ->
                when {
                    response.isSuccessful -> ObjectStoragePutResult.Success
                    response.code in 400..499 -> ObjectStoragePutResult.UrlRejected
                    else -> ObjectStoragePutResult.Unavailable
                }
            }
        } catch (_: IOException) {
            ObjectStoragePutResult.Unavailable
        }
    }
}

sealed interface MarkerPhotoUploadOutcome {
    // 지금 더 할 일이 없다. 올린 결과나 실패는 업로드 작업 행에 저장돼 있다.
    data object Done : MarkerPhotoUploadOutcome

    data object Retry : MarkerPhotoUploadOutcome
}

// 저장해 둔 사진 한 장을 올린다. 기존 마커의 사진이면 첨부 요청까지 outbox에 넣는다.
class MarkerPhotoUploader(
    private val dao: MarkerPhotoUploadDao,
    private val outboxDao: OutboxDao,
    private val syncClient: SyncClient,
    private val apiClient: SuriMapApiClient,
    private val accessTokenFor: suspend (authorAccountId: String) -> AuthorAccessToken,
    private val objectStorage: ObjectStorageUploader = HttpObjectStorageUploader(),
    private val clockOffsetMs: () -> Long? = { 0L },
    private val clockSyncedAt: () -> Instant? = { Instant.now() }
) {
    // 마지막 시도에서도 올리지 못하면 실패로 저장한다. 원본은 남으므로 사용자가 화면에서 다시 시도할 수 있다.
    suspend fun upload(uploadId: String, lastAttempt: Boolean = false): MarkerPhotoUploadOutcome {
        val upload = dao.findById(uploadId) ?: return MarkerPhotoUploadOutcome.Done
        val outcome =
            when (MarkerPhotoUploadStatus.valueOf(upload.status)) {
                MarkerPhotoUploadStatus.PENDING -> putFile(upload)
                MarkerPhotoUploadStatus.UPLOADED -> enqueueAttach(upload)
                MarkerPhotoUploadStatus.FAILED -> MarkerPhotoUploadOutcome.Done
            }
        return if (outcome == MarkerPhotoUploadOutcome.Retry && lastAttempt) {
            // 업로드 주소가 거절돼 키가 바뀌었을 수 있어 행을 다시 읽는다.
            dao.findById(uploadId)?.let { fail(it) } ?: MarkerPhotoUploadOutcome.Done
        } else {
            outcome
        }
    }

    private suspend fun putFile(upload: MarkerPhotoUploadEntity): MarkerPhotoUploadOutcome {
        val incidentClosedAt = outboxDao.findIncidentClosedAt(upload.incidentId, upload.policePhoneId)
        if (incidentClosedAt != null && upload.createdAtMillis > incidentClosedAt) {
            return fail(upload)
        }
        val accessToken =
            when (val token = accessTokenFor(upload.authorAccountId)) {
                is AuthorAccessToken.Available -> token.accessToken
                // 작성 계정이 다시 로그인해 수색 지도를 열면 다시 예약된다.
                AuthorAccessToken.Missing -> return MarkerPhotoUploadOutcome.Done
                AuthorAccessToken.Unavailable -> return MarkerPhotoUploadOutcome.Retry
            }
        val bytes =
            withContext(Dispatchers.IO) { runCatching { File(upload.filePath).readBytes() }.getOrNull() }
                ?: return fail(upload)
        val response =
            try {
                apiClient.execute(uploadUrlRequest(upload, accessToken))
            } catch (_: SuriMapNetworkException) {
                return MarkerPhotoUploadOutcome.Retry
            }
        if (!response.isSuccessful) {
            val retryable = response.statusCode >= 500 || response.statusCode in RETRYABLE_CLIENT_ERRORS
            return if (retryable) MarkerPhotoUploadOutcome.Retry else fail(upload)
        }
        val target = MarkerPhotoUploadUrlResponse.fromJson(response.body) ?: return fail(upload)
        if (target.maxSizeBytes != null && upload.sizeBytes > target.maxSizeBytes) {
            return fail(upload)
        }
        return when (objectStorage.put(ObjectStoragePutRequest(target.uploadUrl, upload.contentType, bytes))) {
            ObjectStoragePutResult.Unavailable -> MarkerPhotoUploadOutcome.Retry
            ObjectStoragePutResult.UrlRejected -> {
                dao.replaceUploadUrlKey(upload.uploadId, upload.uploadUrlKey, newMarkerPhotoUploadUrlKey())
                MarkerPhotoUploadOutcome.Retry
            }
            ObjectStoragePutResult.Success -> {
                val uploaded = MarkerPhotoUploadStatus.UPLOADED.name
                if (dao.saveResult(upload.uploadId, upload.uploadUrlKey, uploaded, target.photoId) == 0) {
                    MarkerPhotoUploadOutcome.Done
                } else {
                    enqueueAttach(upload.copy(status = uploaded, photoId = target.photoId))
                }
            }
        }
    }

    // 첨부 요청의 ID는 업로드 주소 키에서 만든다. 앱이 중간에 꺼져 다시 실행돼도 같은 첨부 요청이 두 번 저장되지 않는다.
    private suspend fun enqueueAttach(upload: MarkerPhotoUploadEntity): MarkerPhotoUploadOutcome {
        if (upload.purpose != MarkerPhotoUploadPurpose.ATTACH.name || upload.outboxId != null) {
            return MarkerPhotoUploadOutcome.Done
        }
        val operationId = UUID.nameUUIDFromBytes("attach:${upload.uploadUrlKey}".toByteArray()).toString()
        val outboxId =
            outboxDao.findByIdempotencyKey("idem-$operationId")?.outboxId
                ?: when (val result = attachPhoto(upload, operationId)) {
                    is MarkerWriteResult.Enqueued -> result.outboxId
                    is MarkerWriteResult.Rejected -> result.failedOutboxId
                    MarkerWriteResult.Blocked -> return fail(upload)
                }
        dao.linkAttachRequest(upload.uploadId, upload.uploadUrlKey, outboxId)
        return MarkerPhotoUploadOutcome.Done
    }

    private suspend fun attachPhoto(upload: MarkerPhotoUploadEntity, operationId: String): MarkerWriteResult =
        MarkerLocalRecorder(
            syncClient = syncClient,
            now = { Instant.ofEpochMilli(upload.createdAtMillis) },
            clockOffsetMs = clockOffsetMs,
            clockSyncedAt = clockSyncedAt,
            idFactory = { operationId }
        ).attachPhoto(
            context =
            MarkerWriteContext(
                incidentId = upload.incidentId,
                opId = upload.opId,
                policePhoneId = upload.policePhoneId,
                accountId = upload.authorAccountId
            ),
            input =
            MarkerPhotoAttachInput(
                markerId = upload.markerId,
                photoId = upload.photoId,
                contentType = upload.contentType,
                sizeBytes = upload.sizeBytes,
                width = upload.width,
                height = upload.height
            )
        )

    private suspend fun fail(upload: MarkerPhotoUploadEntity): MarkerPhotoUploadOutcome {
        dao.saveResult(upload.uploadId, upload.uploadUrlKey, MarkerPhotoUploadStatus.FAILED.name, photoId = null)
        return MarkerPhotoUploadOutcome.Done
    }

    private fun uploadUrlRequest(upload: MarkerPhotoUploadEntity, accessToken: String): SuriMapApiRequest {
        val file =
            arrayOf(
                "contentType" to jsonString(upload.contentType),
                "sizeBytes" to jsonNumber(upload.sizeBytes),
                "clientTs" to jsonInstant(Instant.ofEpochMilli(upload.createdAtMillis))
            )
        val attach = upload.purpose == MarkerPhotoUploadPurpose.ATTACH.name
        return SuriMapApiRequest(
            method = "POST",
            path =
            if (attach) {
                "/api/markers/${encodePathSegment(upload.markerId)}/photos/upload-url"
            } else {
                "/api/markers/photos/upload-url"
            },
            body =
            if (attach) {
                jsonObject(*file)
            } else {
                jsonObject(
                    "markerId" to jsonString(upload.markerId),
                    "incidentId" to jsonString(upload.incidentId),
                    "opId" to jsonString(upload.opId),
                    *file
                )
            },
            accessToken = accessToken,
            idempotencyKey = upload.uploadUrlKey
        )
    }

    private fun encodePathSegment(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.toString()).replace("+", "%20")

    private companion object {
        val RETRYABLE_CLIENT_ERRORS = setOf(401, 408, 429)
    }
}
