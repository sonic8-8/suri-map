package com.surimap.feature.marker

import androidx.room.Room
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import com.surimap.core.auth.AuthorAccessToken
import com.surimap.core.database.MarkerPhotoUploadEntity
import com.surimap.core.database.MarkerPhotoUploadPurpose
import com.surimap.core.database.OutboxEntity
import com.surimap.core.database.SuriMapDatabase
import com.surimap.core.network.SuriMapApiClient
import com.surimap.core.sync.RoomSyncClient
import com.surimap.feature.marker.data.HttpObjectStorageUploader
import com.surimap.feature.marker.data.MarkerCreatePhotoInput
import com.surimap.feature.marker.data.MarkerLocalRecorder
import com.surimap.feature.marker.data.MarkerLocation
import com.surimap.feature.marker.data.MarkerPhotoUploadOutcome
import com.surimap.feature.marker.data.MarkerPhotoUploadPayload
import com.surimap.feature.marker.data.MarkerPhotoUploadScheduler
import com.surimap.feature.marker.data.MarkerPhotoUploadStore
import com.surimap.feature.marker.data.MarkerPhotoUploadUrlResponse
import com.surimap.feature.marker.data.MarkerPhotoUploadWorker
import com.surimap.feature.marker.data.MarkerPhotoUploader
import com.surimap.feature.marker.data.MarkerUpsertInput
import com.surimap.feature.marker.data.MarkerWriteContext
import com.surimap.feature.marker.data.ObjectStoragePutRequest
import com.surimap.feature.marker.data.ObjectStoragePutResult
import com.surimap.feature.marker.ui.MarkerCreateSheetUiState
import com.surimap.feature.marker.ui.MarkerDetailPhotoStatus
import com.surimap.feature.marker.ui.MarkerPhotoStage
import com.surimap.feature.marker.ui.toCreatePhotoUiStates
import com.surimap.feature.marker.ui.toDetailPhotoUiStates
import com.surimap.testing.StubCallFactory
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.markerIdFixture
import com.surimap.testing.opIdFixture
import com.surimap.testing.photoIdFixture
import com.surimap.testing.policePhoneIdFixture
import java.io.File
import java.io.IOException
import java.net.URI
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MarkerPhotoUploaderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: SuriMapDatabase
    private lateinit var store: MarkerPhotoUploadStore

    // 실제 서버처럼 같은 멱등 키에는 같은 사진 ID와 업로드 주소를 돌려준다.
    private val uploadUrlKeys = mutableListOf<String>()
    private val uploadUrlRequests = mutableListOf<Request>()
    private val putRequests = mutableListOf<Request>()
    private var uploadUrlStatus = 201
    private var uploadUrlError = """{"error":"write_conflict"}"""
    private var putStatus = 200
    private var online = true
    private var accessToken: AuthorAccessToken = AuthorAccessToken.Available("token-1")

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            SuriMapDatabase::class.java
        ).build()
        store = newStore()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun attachedPhotoIsStoredBeforeUploadAndThenEnqueuedOnce() = runBlocking {
        val upload = store.save(CONTEXT, MarkerPhotoUploadPurpose.ATTACH, PAYLOAD)!!
        assertArrayEquals(PHOTO_BYTES, File(upload.filePath).readBytes())
        assertEquals("PENDING", reload(upload).status)

        assertEquals(MarkerPhotoUploadOutcome.Done, uploader().upload(upload.uploadId))
        assertEquals(MarkerPhotoUploadOutcome.Done, uploader().upload(upload.uploadId))

        val request = uploadUrlRequests.single()
        assertEquals("/api/markers/$MARKER_ID/photos/upload-url", request.url.encodedPath)
        assertEquals("Bearer token-1", request.header("Authorization"))
        assertNull(request.header("X-PolicePhone-Id"))
        val attachedAt = Instant.ofEpochMilli(upload.createdAtMillis)
        assertEquals(
            """{"contentType":"image/jpeg","sizeBytes":4,"clientTs":"$attachedAt"}""",
            readRequestBody(request).decodeToString()
        )
        assertArrayEquals(PHOTO_BYTES, readRequestBody(putRequests.single()))
        val attach = outboxRows().single()
        assertEquals("/api/markers/$MARKER_ID/photos/${photoId(1)}/attach", attach.requestPath)
        assertEquals(
            """{"sizeBytes":4,"contentType":"image/jpeg","width":1280,"height":960,"clientTs":"$attachedAt"}""",
            attach.payloadJson
        )
        assertEquals(ACCOUNT_ID, attach.authorAccountId)
        assertEquals(attach.outboxId, reload(upload).outboxId)
        assertTrue(File(upload.filePath).exists())
    }

    @Test
    fun photoUploadedLaterKeepsTimeWhenOfficerAttachedIt() = runBlocking {
        // given
        val saved = store.save(CONTEXT, MarkerPhotoUploadPurpose.ATTACH, PAYLOAD)!!
        val attachedAt = Instant.parse("2026-05-11T05:58:00Z")
        val upload = saved.copy(createdAtMillis = attachedAt.toEpochMilli())
        database.markerPhotoUploadDao().deleteById(upload.uploadId)
        database.markerPhotoUploadDao().insert(upload)

        // when
        uploader().upload(upload.uploadId)

        // then
        val attach = outboxRows().single()
        assertTrue(
            readRequestBody(uploadUrlRequests.single()).decodeToString().contains("\"clientTs\":\"$attachedAt\"")
        )
        assertTrue(attach.payloadJson.contains("\"clientTs\":\"$attachedAt\""))
        assertEquals(attachedAt.toEpochMilli(), attach.clientRequestedAt)
    }

    @Test
    fun photoAttachedUntilIncidentCloseIsUploadedAndAttachedAfterClose() = runBlocking {
        listOf(0L, 1_000L).forEach { closedAfterMillis ->
            // given
            createMarker("marker-closed-$closedAfterMillis", photos = emptyList())
            val upload = store.save(CONTEXT, MarkerPhotoUploadPurpose.ATTACH, PAYLOAD)!!
            closeIncident(upload.createdAtMillis + closedAfterMillis)

            // when
            uploader().upload(upload.uploadId)

            // then
            assertEquals("UPLOADED", reload(upload).status)
            val attach = database.outboxDao().findById(reload(upload).outboxId!!)!!
            assertEquals("PENDING", attach.idempotencyStatus)
            assertEquals(upload.createdAtMillis, attach.clientRequestedAt)
        }
    }

    @Test
    fun photoAttachedAfterIncidentCloseIsNotUploaded() = runBlocking {
        // given
        createMarker(MARKER_ID, photos = emptyList())
        val upload = store.save(CONTEXT, MarkerPhotoUploadPurpose.ATTACH, PAYLOAD)!!
        closeIncident(upload.createdAtMillis - 1)

        // when
        uploader().upload(upload.uploadId)

        // then
        assertEquals("FAILED", reload(upload).status)
        assertTrue(uploadUrlRequests.isEmpty())
    }

    @Test
    fun retryAfterAppRestartReusesSameUploadAndIdempotencyKey() = runBlocking {
        val upload = store.save(CONTEXT, MarkerPhotoUploadPurpose.ATTACH, PAYLOAD)!!
        putStatus = 503
        assertEquals(MarkerPhotoUploadOutcome.Retry, uploader().upload(upload.uploadId))
        online = false
        assertEquals(MarkerPhotoUploadOutcome.Retry, uploader().upload(upload.uploadId))
        online = true
        putStatus = 200

        assertEquals(MarkerPhotoUploadOutcome.Done, uploader().upload(upload.uploadId))

        assertEquals(1, uploadUrlKeys.size)
        assertEquals("/api/markers/$MARKER_ID/photos/${photoId(1)}/attach", outboxRows().single().requestPath)
    }

    @Test
    fun rejectedUploadUrlIsReplacedWithNewOne() = runBlocking {
        val upload = store.save(CONTEXT, MarkerPhotoUploadPurpose.ATTACH, PAYLOAD)!!
        putStatus = 403
        assertEquals(MarkerPhotoUploadOutcome.Retry, uploader().upload(upload.uploadId))
        putStatus = 200

        assertEquals(MarkerPhotoUploadOutcome.Done, uploader().upload(upload.uploadId))

        assertEquals(2, uploadUrlKeys.size)
        assertEquals("/api/markers/$MARKER_ID/photos/${photoId(2)}/attach", outboxRows().single().requestPath)
    }

    @Test
    fun rejectedUploadRequestFailsAndKeepsOriginalUntilUserRetries() = runBlocking {
        val upload = store.save(CONTEXT, MarkerPhotoUploadPurpose.ATTACH, PAYLOAD)!!
        uploadUrlStatus = 409
        assertEquals(MarkerPhotoUploadOutcome.Done, uploader().upload(upload.uploadId))
        assertEquals("FAILED", reload(upload).status)
        assertTrue(File(upload.filePath).exists())
        uploadUrlStatus = 201

        store.restart(upload.uploadId, MARKER_ID, OP_ID)
        assertEquals(MarkerPhotoUploadOutcome.Done, uploader().upload(upload.uploadId))

        assertNotEquals(upload.uploadUrlKey, reload(upload).uploadUrlKey)
        assertEquals(1, outboxRows().size)
    }

    @Test
    fun uploadWaitsWhenAuthorTokenIsMissing() = runBlocking {
        val upload = store.save(CONTEXT, MarkerPhotoUploadPurpose.ATTACH, PAYLOAD)!!
        accessToken = AuthorAccessToken.Missing

        assertEquals(MarkerPhotoUploadOutcome.Done, uploader().upload(upload.uploadId))

        assertEquals("PENDING", reload(upload).status)
        assertTrue(uploadUrlRequests.isEmpty())
        assertEquals(listOf(upload.uploadId), store.unfinishedAttachments(INCIDENT_ID, ACCOUNT_ID).map { it.uploadId })
        assertEquals(1, database.outboxDao().countUnsentRowsByAuthor(ACCOUNT_ID))
    }

    @Test
    fun photoStatusFollowsOnlyItsOwnAttachRequest() = runBlocking {
        val first = store.save(CONTEXT, MarkerPhotoUploadPurpose.ATTACH, PAYLOAD)!!
        val second = store.save(CONTEXT, MarkerPhotoUploadPurpose.ATTACH, PAYLOAD)!!
        uploader().upload(first.uploadId)
        uploader().upload(second.uploadId)

        setOutboxStatus(reload(first).outboxId!!, "ACKED")
        val afterFirstAck = detailPhotos(ACCOUNT_ID)
        setOutboxStatus(reload(second).outboxId!!, "FAILED_FINAL")
        val afterSecondFailure = detailPhotos(ACCOUNT_ID)

        assertEquals(MarkerDetailPhotoStatus.Attached, afterFirstAck.getValue(photoId(1)))
        assertEquals(MarkerDetailPhotoStatus.Attaching, afterFirstAck.getValue(photoId(2)))
        assertEquals(MarkerDetailPhotoStatus.Attached, afterSecondFailure.getValue(photoId(1)))
        assertEquals(MarkerDetailPhotoStatus.Failed, afterSecondFailure.getValue(photoId(2)))
        assertTrue(detailPhotos("acct-other").isEmpty())
    }

    @Test
    fun originalIsDeletedOnlyAfterServerAck() = runBlocking {
        val upload = store.save(CONTEXT, MarkerPhotoUploadPurpose.ATTACH, PAYLOAD)!!
        uploader().upload(upload.uploadId)

        listOf("PENDING", "SENDING", "FAILED_RETRYABLE", "FAILED_FINAL").forEach { status ->
            setOutboxStatus(reload(upload).outboxId!!, status)
            store.deleteAcked()
            assertTrue(status, File(upload.filePath).exists())
        }
        setOutboxStatus(reload(upload).outboxId!!, "ACKED")
        store.deleteAcked()

        assertFalse(File(upload.filePath).exists())
        assertNull(database.markerPhotoUploadDao().findById(upload.uploadId))
    }

    @Test
    fun createPhotoIsUploadedBeforeMarkerAndDeletedAfterMarkerAck() = runBlocking {
        val upload = store.save(CONTEXT, MarkerPhotoUploadPurpose.CREATE, PAYLOAD)!!
        assertEquals(null, createPhotos().single().photoId)

        uploader().upload(upload.uploadId)

        val request = uploadUrlRequests.single()
        assertEquals("/api/markers/photos/upload-url", request.url.encodedPath)
        assertEquals(
            """{"markerId":"$MARKER_ID","incidentId":"$INCIDENT_ID","opId":"$OP_ID",""" +
                """"contentType":"image/jpeg","sizeBytes":4,""" +
                """"clientTs":"${Instant.ofEpochMilli(upload.createdAtMillis)}"}""",
            readRequestBody(request).decodeToString()
        )
        assertTrue(outboxRows().isEmpty())
        val photo = createPhotos().single()
        assertEquals(photoId(1), photo.photoId)
        assertEquals(MarkerPhotoStage.Attach, photo.stage)
        assertEquals(Instant.ofEpochMilli(upload.createdAtMillis), photo.clientTs)

        createMarker(MARKER_ID, photos = listOf(MarkerCreatePhotoInput(photoId(1), 4L, "image/jpeg")))
        store.deleteAcked()
        assertTrue(File(upload.filePath).exists())
        assertTrue(unsavedPhotos(NEW_DRAFT_ID).isEmpty())
        setOutboxStatus(outboxRows().single().outboxId, "ACKED")
        store.deleteAcked()
        assertFalse(File(upload.filePath).exists())
    }

    @Test
    fun unsavedCreatePhotoIsRestoredWithSameUploadAndFreshUrl() = runBlocking {
        val upload = store.save(CONTEXT, MarkerPhotoUploadPurpose.CREATE, PAYLOAD)!!
        uploader().upload(upload.uploadId)
        assertTrue(unsavedPhotos(draftMarkerId = MARKER_ID).isEmpty())
        assertTrue(unsavedPhotos(NEW_DRAFT_ID, accountId = "acct-other").isEmpty())

        store = newStore()
        val restored = unsavedPhotos(NEW_DRAFT_ID).single()
        store.restart(restored.uploadId, NEW_DRAFT_ID, "op-next")
        uploader().upload(restored.uploadId)

        assertEquals(upload.uploadId, restored.uploadId)
        assertTrue(readRequestBody(uploadUrlRequests.last()).decodeToString().contains("\"opId\":\"op-next\""))
        assertEquals(photoId(2), reload(upload).photoId)
        assertTrue(unsavedPhotos(NEW_DRAFT_ID).isEmpty())

        store.discardCreatePhotos(NEW_DRAFT_ID)
        assertFalse(File(upload.filePath).exists())
    }

    @Test
    fun markerWithoutPhotoIsSavedOfflineWhileUnsavedPhotoIsKept() = runBlocking {
        val upload = store.save(CONTEXT, MarkerPhotoUploadPurpose.CREATE, PAYLOAD)!!
        uploader().upload(upload.uploadId)
        val stored = reload(upload)
        online = false

        val photos = createPhotos(NEW_DRAFT_ID)
        val sheet =
            MarkerCreateSheetUiState.default().copy(
                draftMarkerId = NEW_DRAFT_ID,
                photos = photos,
                photoCount = photos.size,
                unsavedPhotoCount = unsavedPhotos(NEW_DRAFT_ID).size
            )
        assertTrue(photos.isEmpty())
        assertEquals(1, sheet.unsavedPhotoCount)
        assertTrue(sheet.canSave)
        createMarker(NEW_DRAFT_ID, photos = emptyList())
        store.discardCreatePhotos(NEW_DRAFT_ID)

        assertFalse(outboxRows().single().payloadJson.contains(photoId(1)))
        assertEquals(stored, reload(upload))
        assertTrue(File(upload.filePath).exists())
    }

    @Test
    fun failedCreatePhotoOffersRetry() = runBlocking {
        val upload = store.save(CONTEXT, MarkerPhotoUploadPurpose.CREATE, PAYLOAD)!!
        uploadUrlStatus = 503
        assertEquals(MarkerPhotoUploadOutcome.Retry, uploader().upload(upload.uploadId))
        assertFalse(createPhotos().single().retryAvailable)

        assertEquals(MarkerPhotoUploadOutcome.Done, uploader().upload(upload.uploadId, lastAttempt = true))

        assertTrue(createPhotos().single().retryAvailable)
        assertTrue(File(upload.filePath).exists())
    }

    @Test
    fun invalidPhotoOrMissingContextIsNotStored() = runBlocking {
        assertNull(store.save(CONTEXT.copy(accountId = null), MarkerPhotoUploadPurpose.ATTACH, PAYLOAD))
        assertNull(store.save(CONTEXT.copy(policePhoneId = null), MarkerPhotoUploadPurpose.ATTACH, PAYLOAD))
        assertNull(store.save(CONTEXT, MarkerPhotoUploadPurpose.ATTACH, PAYLOAD.copy(contentType = null)))
        assertNull(
            store.save(CONTEXT, MarkerPhotoUploadPurpose.ATTACH, PAYLOAD.copy(bytes = ByteArray(10_485_761)))
        )
    }

    @Test
    fun uploadWorkWaitsForNetworkAndKeepsUploadId() {
        val enqueued = mutableListOf<Triple<String, ExistingWorkPolicy, OneTimeWorkRequest>>()

        MarkerPhotoUploadScheduler { name, policy, request -> enqueued += Triple(name, policy, request) }
            .schedule(uploadId = "upload-1", apiBaseUrl = "https://suri-map.example.com/api")

        val (name, policy, request) = enqueued.single()
        assertEquals("marker-photo-upload-upload-1", name)
        assertEquals(ExistingWorkPolicy.APPEND_OR_REPLACE, policy)
        assertEquals(NetworkType.CONNECTED, request.workSpec.constraints.requiredNetworkType)
        assertEquals("upload-1", request.workSpec.input.getString(MarkerPhotoUploadWorker.KEY_UPLOAD_ID))
    }

    @Test
    fun uploadUrlResponseRequiresPhotoIdAndHttpUrl() {
        assertEquals(
            MarkerPhotoUploadUrlResponse(PHOTO_ID, URI.create(UPLOAD_URL), 10_485_760L),
            MarkerPhotoUploadUrlResponse.fromJson(
                """{"photoId":"$PHOTO_ID","uploadUrl":"$UPLOAD_URL","maxSizeBytes":10485760,"version":1}"""
            )
        )
        assertNull(MarkerPhotoUploadUrlResponse.fromJson("""{"uploadUrl":"$UPLOAD_URL"}"""))
        assertNull(MarkerPhotoUploadUrlResponse.fromJson("""{"photoId":"$PHOTO_ID","uploadUrl":"not-a-url"}"""))
        assertNull(MarkerPhotoUploadUrlResponse.fromJson(null))
    }

    @Test
    fun httpObjectStorageUploaderPutsBytesToPresignedUrlWithoutAppHeaders() = runBlocking {
        val requests = mutableListOf<Request>()
        val uploader =
            HttpObjectStorageUploader(
                StubCallFactory { request ->
                    requests += request
                    200 to ""
                }
            )

        assertEquals(ObjectStoragePutResult.Success, uploader.put(PUT_REQUEST))

        val request = requests.single()
        assertEquals("PUT", request.method)
        assertEquals(UPLOAD_URL, request.url.toString())
        assertEquals("image/jpeg", request.header("Content-Type"))
        assertNull(request.header("Authorization"))
        assertNull(request.header("X-Client-Channel"))
        assertArrayEquals(PHOTO_BYTES, readRequestBody(request))
    }

    @Test
    fun httpObjectStorageUploaderMapsHttpAndNetworkFailures() = runBlocking {
        val serverError = HttpObjectStorageUploader(StubCallFactory { 500 to "" }).put(PUT_REQUEST)
        val rejected = HttpObjectStorageUploader(StubCallFactory { 403 to "" }).put(PUT_REQUEST)
        val offline = HttpObjectStorageUploader(StubCallFactory { throw IOException("offline") }).put(PUT_REQUEST)

        assertEquals(ObjectStoragePutResult.Unavailable, serverError)
        assertEquals(ObjectStoragePutResult.UrlRejected, rejected)
        assertEquals(ObjectStoragePutResult.Unavailable, offline)
    }

    private fun newStore() = MarkerPhotoUploadStore(folder.root, database.markerPhotoUploadDao())

    private fun uploader() = MarkerPhotoUploader(
        dao = database.markerPhotoUploadDao(),
        outboxDao = database.outboxDao(),
        syncClient = RoomSyncClient(database),
        apiClient =
        SuriMapApiClient(
            baseUrl = "https://suri-map.example.com/api",
            callFactory = StubCallFactory(::respondToUploadUrlRequest)
        ),
        accessTokenFor = { accessToken },
        objectStorage =
        HttpObjectStorageUploader(
            StubCallFactory { request ->
                putRequests += request
                putStatus to ""
            }
        )
    )

    private fun respondToUploadUrlRequest(request: Request): Pair<Int, String> {
        if (!online) throw IOException("offline")
        uploadUrlRequests += request
        if (uploadUrlStatus != 201) return uploadUrlStatus to uploadUrlError
        val key = request.header("Idempotency-Key")!!
        if (key !in uploadUrlKeys) uploadUrlKeys += key
        val number = uploadUrlKeys.indexOf(key) + 1
        return 201 to """{"photoId":"${photoId(number)}","uploadUrl":"$UPLOAD_URL-$number","maxSizeBytes":10485760}"""
    }

    private suspend fun reload(upload: MarkerPhotoUploadEntity) =
        database.markerPhotoUploadDao().findById(upload.uploadId)!!

    private suspend fun outboxRows(): List<OutboxEntity> = database.outboxDao().findByIncidentId(INCIDENT_ID)

    private suspend fun closeIncident(closedAtMillis: Long) {
        database.outboxDao().markIncidentClosed(INCIDENT_ID, CONTEXT.policePhoneId!!, closedAtMillis)
    }

    private suspend fun setOutboxStatus(outboxId: String, status: String) {
        database.outboxDao().upsert(database.outboxDao().findById(outboxId)!!.copy(idempotencyStatus = status))
    }

    private suspend fun detailPhotos(accountId: String): Map<String, MarkerDetailPhotoStatus> =
        store.observe(MARKER_ID, accountId, MarkerPhotoUploadPurpose.ATTACH).first()
            .toDetailPhotoUiStates(serverPhotos = emptyList())
            .associate { photo -> photo.photoId to photo.status }

    private suspend fun createPhotos(markerId: String = MARKER_ID) =
        store.observe(markerId, ACCOUNT_ID, MarkerPhotoUploadPurpose.CREATE).first().toCreatePhotoUiStates()

    private suspend fun unsavedPhotos(draftMarkerId: String, accountId: String = ACCOUNT_ID) =
        store.observeUnsavedMarkerPhotos(INCIDENT_ID, accountId, draftMarkerId).first()

    private suspend fun createMarker(markerId: String, photos: List<MarkerCreatePhotoInput>) {
        MarkerLocalRecorder(syncClient = RoomSyncClient(database), localMarkerDao = database.localMarkerDao())
            .createMarker(
                CONTEXT,
                MarkerUpsertInput(
                    markerId = markerId,
                    type = "CLUE",
                    location = MarkerLocation(126.9134, 35.1631),
                    photos = photos
                )
            )
    }

    private fun readRequestBody(request: Request): ByteArray =
        okio.Buffer().also { buffer -> request.body!!.writeTo(buffer) }.readByteArray()

    private companion object {
        val INCIDENT_ID = incidentIdFixture("precinct-first-001")
        val OP_ID = opIdFixture("precinct-first-001")
        val MARKER_ID = markerIdFixture("precinct-clue-001")
        val PHOTO_ID = photoIdFixture("precinct-clue-001")
        const val ACCOUNT_ID = "acct-precinct-first"
        const val NEW_DRAFT_ID = "marker-new-draft"
        const val UPLOAD_URL = "https://object-storage.local/bucket/photo-precinct-clue-001"
        val PHOTO_BYTES = byteArrayOf(1, 2, 3, 4)
        val CONTEXT =
            MarkerWriteContext(
                incidentId = INCIDENT_ID,
                opId = OP_ID,
                policePhoneId = policePhoneIdFixture("precinct-001"),
                accountId = ACCOUNT_ID
            )
        val PAYLOAD =
            MarkerPhotoUploadPayload(
                markerId = MARKER_ID,
                contentType = "image/jpeg",
                bytes = PHOTO_BYTES,
                width = 1280,
                height = 960
            )
        val PUT_REQUEST = ObjectStoragePutRequest(URI.create(UPLOAD_URL), "image/jpeg", PHOTO_BYTES)

        fun photoId(number: Int): String = photoIdFixture("uploaded-$number")
    }
}
