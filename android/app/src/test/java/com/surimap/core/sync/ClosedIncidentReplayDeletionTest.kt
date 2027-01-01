package com.surimap.core.sync

import androidx.room.Room
import com.surimap.core.database.MarkerPhotoUploadEntity
import com.surimap.core.database.MarkerPhotoUploadPurpose
import com.surimap.core.database.OutboxDao
import com.surimap.core.database.OutboxEntity
import com.surimap.core.database.SuriMapDatabase
import com.surimap.core.network.HttpOutboxSender
import com.surimap.core.network.SuriMapApiClient
import com.surimap.core.path.AppendPathBatchCommand
import com.surimap.core.path.PathPoint
import com.surimap.core.path.SearchPathRepository
import com.surimap.feature.marker.data.MarkerLocalRecorder
import com.surimap.feature.marker.data.MarkerLocation
import com.surimap.feature.marker.data.MarkerPhotoUploadPayload
import com.surimap.feature.marker.data.MarkerPhotoUploadStore
import com.surimap.feature.marker.data.MarkerUpsertInput
import com.surimap.feature.marker.data.MarkerWriteContext
import com.surimap.feature.marker.data.MarkerWriteResult
import com.surimap.feature.marker.ui.MarkerSaveStatus
import com.surimap.feature.marker.ui.observeMarkerSaveStatus
import com.surimap.testing.StubCallFactory
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.opIdFixture
import com.surimap.testing.policePhoneIdFixture
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class ClosedIncidentReplayDeletionTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: SuriMapDatabase

    @Before
    fun setUp() {
        database =
            Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), SuriMapDatabase::class.java).build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun closedIncidentAnswerDeletesRecordDraftLocalMarkerAndCreatePhoto() = runBlocking {
        // given
        val rejected = createMarker("marker-rejected")
        val photo = savePhoto(MarkerPhotoUploadPurpose.CREATE, "marker-rejected")
        val otherPhoto = savePhoto(MarkerPhotoUploadPurpose.CREATE, "marker-other")
        assertNotNull(database.localWriteDraftDao().findById(rejected))

        // when
        val result = replay(httpSender(409, "incident_closed"))

        // then
        assertEquals(1, result.finalFailureCount)
        assertFalse(result.shouldRetry)
        assertNull(database.outboxDao().findById(rejected))
        assertNull(database.localWriteDraftDao().findById(rejected))
        assertNull(database.localMarkerDao().findById("marker-rejected"))
        assertPhotoDeleted(photo)
        assertPhotoKept(otherPhoto)
    }

    @Test
    fun closedIncidentAnswerDeletesOnlyPhotoOfRejectedRecord() = runBlocking {
        // given
        val rejected = createMarker("marker-rejected")
        val photo = savePhoto(MarkerPhotoUploadPurpose.ATTACH, "marker-1", rejected)
        val otherPhoto = savePhoto(MarkerPhotoUploadPurpose.ATTACH, "marker-1", "outbox-other")

        // when
        replay(httpSender(409, "incident_closed"))

        // then
        assertPhotoDeleted(photo)
        assertPhotoKept(otherPhoto)
    }

    @Test
    fun closedIncidentAnswerDeletesRecordSentAgainAfterRetryableFailure() = runBlocking {
        // given
        val rejected = createMarker("marker-rejected")
        val row = row(rejected)
        database.outboxDao().upsert(
            row.copy(
                idempotencyStatus = OutboxStatus.FAILED_RETRYABLE.name,
                localMirrorStatus = HarnessSyncStatus.FAILED.name,
                lastError = "network_unavailable"
            )
        )

        // when
        replay(httpSender(409, "incident_closed"))

        // then
        assertNull(database.outboxDao().findById(rejected))
    }

    @Test
    fun otherFinalFailureKeepsRecordLocalMarkerAndPhoto() = runBlocking {
        // given
        val rejected = createMarker("marker-rejected")
        val photo = savePhoto(MarkerPhotoUploadPurpose.CREATE, "marker-rejected")

        // when
        val result = replay(httpSender(409, "op_mismatch"))

        // then
        assertEquals(1, result.finalFailureCount)
        assertEquals(OutboxStatus.FAILED_FINAL.name, row(rejected).idempotencyStatus)
        assertEquals("op_mismatch", row(rejected).lastError)
        assertNotNull(database.localMarkerDao().findById("marker-rejected"))
        assertPhotoKept(photo)
    }

    @Test
    fun closedIncidentAnswerKeepsRecordAckedDuringRequest() = runBlocking {
        // given
        val acked = createMarker("marker-acked")
        val photo = savePhoto(MarkerPhotoUploadPurpose.CREATE, "marker-acked")
        val sender = object : OutboxSender {
            override suspend fun send(row: OutboxEntity): SendResult {
                database.outboxDao().upsert(row.copy(idempotencyStatus = OutboxStatus.ACKED.name))
                return SendResult.FINAL_FAILURE
            }

            override fun finalFailureErrorCode(): String = "incident_closed"
        }

        // when
        replay(sender)

        // then
        assertEquals(OutboxStatus.ACKED.name, row(acked).idempotencyStatus)
        assertNotNull(database.localMarkerDao().findById("marker-acked"))
        assertPhotoKept(photo)
    }

    @Test
    fun recordAckedWhileEarlierRecordIsSentIsNotSentOrDeleted() = runBlocking {
        // given
        val first = createMarker("marker-first")
        val acked = createMarker("marker-acked")
        val photo = savePhoto(MarkerPhotoUploadPurpose.CREATE, "marker-acked")
        val sent = mutableListOf<String>()
        val sender = answeringSender("incident_closed") { row ->
            sent += row.outboxId
            if (row.outboxId == first) {
                setAcked(acked)
                SendResult.ACKED
            } else {
                SendResult.FINAL_FAILURE
            }
        }

        // when
        val result = replay(sender)

        // then
        assertEquals(OutboxStatus.ACKED.name, database.outboxDao().findById(acked)?.idempotencyStatus)
        assertNotNull(database.localMarkerDao().findById("marker-acked"))
        assertPhotoKept(photo)
        assertEquals(listOf(first), sent)
        assertEquals(1, result.attemptedCount)
    }

    @Test
    fun recordDeletedWhileEarlierRecordIsSentIsNotRecreated() = runBlocking {
        // given
        val first = createMarker("marker-first")
        val deleted = createMarker("marker-deleted")
        val sent = mutableListOf<String>()
        val sender = answeringSender("http_503") { row ->
            sent += row.outboxId
            if (row.outboxId == first) {
                deleteRecord(deleted)
                SendResult.ACKED
            } else {
                SendResult.RETRYABLE_FAILURE
            }
        }

        // when
        replay(sender)

        // then
        assertNull(database.outboxDao().findById(deleted))
        assertEquals(listOf(first), sent)
    }

    @Test
    fun anyAnswerDoesNotRecreateRecordDeletedDuringRequest() = runBlocking {
        SendResult.entries.forEach { answer ->
            // given
            val deleted = createMarker("marker-deleted-$answer")
            val sender = answeringSender("http_503") { row ->
                deleteRecord(row.outboxId)
                answer
            }

            // when
            replay(sender)

            // then
            assertNull(database.outboxDao().findById(deleted))
        }
    }

    @Test
    fun failureAnswerKeepsRecordAckedDuringRequest() = runBlocking {
        listOf(SendResult.RETRYABLE_FAILURE, SendResult.FINAL_FAILURE).forEach { answer ->
            // given
            val acked = createMarker("marker-acked-$answer")
            val sender = answeringSender("http_503") { row ->
                setAcked(row.outboxId)
                answer
            }

            // when
            replay(sender)

            // then
            assertEquals(OutboxStatus.ACKED.name, row(acked).idempotencyStatus)
            assertEquals(
                HarnessSyncStatus.SYNCED.name,
                database.localMarkerDao().findById("marker-acked-$answer")!!.syncStatus
            )
        }
    }

    @Test
    fun ackAnswerIsSavedForRecordFailedDuringRequest() = runBlocking {
        // given
        val outboxId = createMarker("marker-failed")
        val sender = answeringSender("http_503") { row ->
            database.outboxDao().upsert(row.copy(idempotencyStatus = OutboxStatus.FAILED_FINAL.name))
            SendResult.ACKED
        }

        // when
        replay(sender)

        // then
        assertEquals(OutboxStatus.ACKED.name, row(outboxId).idempotencyStatus)
    }

    @Test
    fun failureAnswerKeepsIncidentClosedTimeSavedDuringRequest() = runBlocking {
        // given
        val outboxId = createMarker("marker-closed")
        val closedAt = row(outboxId).clientRequestedAt + 1_000L
        val sender = answeringSender("http_503") {
            database.outboxDao().markIncidentClosed(CONTEXT.incidentId!!, CONTEXT.policePhoneId!!, closedAt)
            SendResult.RETRYABLE_FAILURE
        }

        // when
        replay(sender)

        // then
        assertEquals(OutboxStatus.FAILED_RETRYABLE.name, row(outboxId).idempotencyStatus)
        assertEquals(closedAt, row(outboxId).incidentClosedAt)
    }

    @Test
    fun markerDetailShowsIncidentClosedForDeletedRecord() = runBlocking {
        // given
        val rejected = createMarker("marker-rejected")
        val before = database.outboxDao().observeMarkerSaveStatus(rejected).first()

        // when
        replay(httpSender(409, "incident_closed"))
        val after = database.outboxDao().observeMarkerSaveStatus(rejected).first()

        // then
        assertEquals(rejected to MarkerSaveStatus.PendingSync, before)
        assertEquals(rejected to MarkerSaveStatus.IncidentClosed, after)
    }

    @Test
    fun closeHandlingReportsUnsavedRecordWhenLastSendIsRejected() = runBlocking {
        // given
        val context = contextOf("close-rejected")
        val rejected = createMarker("marker-rejected", context)

        // when
        val result = handleIncidentClosed(httpSender(409, "incident_closed"), context)

        // then
        assertNull(database.outboxDao().findById(rejected))
        assertEquals(0, result.retainedCount)
        assertTrue(result.hasUnsavedRecords)
    }

    @Test
    fun closeHandlingReportsRecordDeletedByEarlierCloseHandling() = runBlocking {
        // given
        val context = contextOf("close-rejected-earlier")
        createMarker("marker-rejected", context)
        handleIncidentClosed(httpSender(409, "incident_closed"), context)

        // when
        val result = handleIncidentClosed(httpSender(409, "incident_closed"), context)

        // then
        assertTrue(result.hasUnsavedRecords)
    }

    @Test
    fun closeHandlingReportsRecordDeletedByOverlappingCloseHandling() = runBlocking {
        // given
        val context = contextOf("close-rejected-overlapping")
        createMarker("marker-rejected", context)
        val overlapping = CompletableDeferred<Deferred<LocalSyncPurgeResult>>()
        val sender = answeringSender("incident_closed") {
            overlapping.complete(
                async(Dispatchers.Unconfined) {
                    handleIncidentClosed(httpSender(409, "incident_closed"), context)
                }
            )
            SendResult.FINAL_FAILURE
        }

        // when
        handleIncidentClosed(sender, context)
        val result = overlapping.await().await()

        // then
        assertTrue(result.hasUnsavedRecords)
    }

    @Test
    fun closeHandlingReportsRecordDeletedByEarlierReplay() = runBlocking {
        // given
        val context = contextOf("replay-rejected-earlier")
        val rejected = createMarker("marker-rejected", context)
        replay(httpSender(409, "incident_closed"), context)
        assertNull(database.outboxDao().findById(rejected))

        // when
        val result = handleIncidentClosed(httpSender(409, "incident_closed"), context)

        // then
        assertEquals(0, result.retainedCount)
        assertTrue(result.hasUnsavedRecords)
    }

    @Test
    fun closeHandlingReportsRecordDeletedByReplayInProgress() = runBlocking {
        // given
        val context = contextOf("replay-rejected-in-progress")
        val rejected = createMarker("marker-rejected", context)
        val closeHandling = CompletableDeferred<Deferred<LocalSyncPurgeResult>>()
        val sender = answeringSender("incident_closed") {
            closeHandling.complete(
                async(Dispatchers.Unconfined) {
                    handleIncidentClosed(httpSender(409, "incident_closed"), context)
                }
            )
            SendResult.FINAL_FAILURE
        }

        // when
        replay(sender, context)
        val result = closeHandling.await().await()

        // then
        assertNull(database.outboxDao().findById(rejected))
        assertEquals(0, result.retainedCount)
        assertTrue(result.hasUnsavedRecords)
    }

    @Test
    fun closeHandlingReportsRecordDeletedByOtherCloseHandlingAfterItsLastSend() = runBlocking {
        // given
        val context = contextOf("close-rejected-after-last-send")
        val rejected = createMarker("marker-rejected", context)
        val closingDao = object : OutboxDao by database.outboxDao() {
            override suspend fun findPurgeAccountingRowsByIncidentId(incidentId: String): List<OutboxEntity> {
                handleIncidentClosed(httpSender(409, "incident_closed"), context)
                return database.outboxDao().findPurgeAccountingRowsByIncidentId(incidentId)
            }
        }

        // when
        val result = handleIncidentClosed(sender = null, context, closingDao)

        // then
        assertNull(database.outboxDao().findById(rejected))
        assertEquals(0, result.retainedCount)
        assertTrue(result.hasUnsavedRecords)
    }

    @Test
    fun closeHandlingReportsRecordWhoseDeletionJustCommitted() = runBlocking {
        // given
        val context = contextOf("close-rejected-just-committed")
        val rejected = createMarker("marker-rejected", context)
        val deletionCommitted = CompletableDeferred<Unit>()
        val closeHandled = CompletableDeferred<Unit>()
        val deletingDao = object : OutboxDao by database.outboxDao() {
            override suspend fun deleteUnsentRecord(
                outboxId: String,
                statuses: List<String>,
                beforeCommit: () -> Unit
            ): Boolean {
                val deleted = database.outboxDao().deleteUnsentRecord(outboxId, statuses, beforeCommit)
                deletionCommitted.complete(Unit)
                closeHandled.await()
                return deleted
            }
        }
        val closingDao = object : OutboxDao by database.outboxDao() {
            override suspend fun findPurgeAccountingRowsByIncidentId(incidentId: String): List<OutboxEntity> {
                launch { replay(httpSender(409, "incident_closed"), context, deletingDao) }
                deletionCommitted.await()
                return database.outboxDao().findPurgeAccountingRowsByIncidentId(incidentId)
            }
        }

        // when
        val result = handleIncidentClosed(sender = null, context, closingDao)
        closeHandled.complete(Unit)

        // then
        assertNull(database.outboxDao().findById(rejected))
        assertEquals(0, result.retainedCount)
        assertTrue(result.hasUnsavedRecords)
    }

    @Test
    fun closeHandlingDoesNotReportUnsavedRecordWhenLastSendIsAcked() = runBlocking {
        // given
        val rejectedContext = contextOf("close-rejected-other")
        createMarker("marker-rejected", rejectedContext)
        handleIncidentClosed(httpSender(409, "incident_closed"), rejectedContext)
        val context = contextOf("close-acked")
        val acked = createMarker("marker-acked", context)

        // when
        val result = handleIncidentClosed(answeringSender("unused") { SendResult.ACKED }, context)

        // then
        assertEquals(OutboxStatus.PURGED.name, row(acked).idempotencyStatus)
        assertFalse(result.hasUnsavedRecords)
    }

    @Test
    fun lastSendDeliversRecordAndGpsBatchStartedUntilIncidentClose() = runBlocking {
        // given
        val context = contextOf("close-recorded-before")
        val marker = createMarker("marker-at-close", context)
        val closedAt = Instant.ofEpochMilli(row(marker).clientRequestedAt)
        val gpsBatch = appendGpsBatch(context, closedAt.minusSeconds(5), closedAt.plusSeconds(5))
        val sent = mutableListOf<String>()
        val sender = answeringSender("unused") { row ->
            sent += row.outboxId
            SendResult.ACKED
        }

        // when
        val result = handleIncidentClosed(sender, context, closedAt = closedAt)

        // then
        assertEquals(setOf(marker, gpsBatch), sent.toSet())
        assertFalse(result.hasUnsavedRecords)
    }

    @Test
    fun closedIncidentAnswerDeletesWholeGpsBatch() = runBlocking {
        // given
        val gpsBatch = appendGpsBatch(CONTEXT, Instant.now(), Instant.now().plusSeconds(5))

        // when
        replay(httpSender(409, "incident_closed"))

        // then
        assertNull(database.outboxDao().findById(gpsBatch))
        assertNull(database.localWriteDraftDao().findById(gpsBatch))
    }

    private suspend fun replay(
        sender: OutboxSender,
        context: MarkerWriteContext = CONTEXT,
        outboxDao: OutboxDao = database.outboxDao()
    ): OutboxReplayResult = outboxReplay(sender, outboxDao)
        .flushPending(policePhoneId = context.policePhoneId!!, incidentId = context.incidentId!!)

    private fun outboxReplay(sender: OutboxSender?, outboxDao: OutboxDao) = RoomOutboxReplay(
        outboxDao = outboxDao,
        senderForAuthor = { sender?.let(AuthorOutboxSender::Ready) ?: AuthorOutboxSender.TokenUnavailable },
        photoUploads = photoStore()
    )

    private suspend fun handleIncidentClosed(
        sender: OutboxSender?,
        context: MarkerWriteContext,
        outboxDao: OutboxDao = database.outboxDao(),
        closedAt: Instant = Instant.now().plusSeconds(60)
    ): LocalSyncPurgeResult = LocalSyncPurgeHookAdapter(
        outboxDao = outboxDao,
        localWriteDraftDao = database.localWriteDraftDao(),
        searchRecordingStateDao = database.searchRecordingStateDao(),
        closeDrainReplay = outboxReplay(sender, outboxDao),
        scheduleReplay = {},
        apiBaseUrl = "https://suri-map.example.com"
    ).handleIncidentClosed(
        incidentId = context.incidentId!!,
        policePhoneId = context.policePhoneId!!,
        closedAt = closedAt.toString(),
        purgeRunId = "purge-run-${context.incidentId}"
    )

    private fun contextOf(incident: String) = CONTEXT.copy(incidentId = incidentIdFixture(incident))

    private fun httpSender(statusCode: Int, errorCode: String): OutboxSender = HttpOutboxSender(
        apiClient = SuriMapApiClient(
            baseUrl = "https://suri-map.example.com/api",
            callFactory = StubCallFactory { statusCode to """{"error":"$errorCode"}""" }
        )
    )

    private fun answeringSender(errorCode: String, answer: suspend (OutboxEntity) -> SendResult): OutboxSender =
        object : OutboxSender {
            override suspend fun send(row: OutboxEntity): SendResult = answer(row)

            override fun retryableFailureErrorCode(): String = errorCode

            override fun finalFailureErrorCode(): String = errorCode
        }

    private suspend fun setAcked(outboxId: String) {
        database.outboxDao().upsert(
            row(outboxId).copy(
                idempotencyStatus = OutboxStatus.ACKED.name,
                localMirrorStatus = HarnessSyncStatus.SYNCED.name
            )
        )
        database.outboxDao().markLocalMarkerSyncStatusByOutboxId(outboxId, HarnessSyncStatus.SYNCED.name, 1L)
    }

    private suspend fun deleteRecord(outboxId: String) {
        val statuses = listOf(OutboxStatus.PENDING.name, OutboxStatus.SENDING.name)
        assertTrue(database.outboxDao().deleteUnsentRecord(outboxId, statuses))
    }

    private suspend fun createMarker(markerId: String, context: MarkerWriteContext = CONTEXT): String {
        val result =
            MarkerLocalRecorder(syncClient = RoomSyncClient(database), localMarkerDao = database.localMarkerDao())
                .createMarker(
                    context,
                    MarkerUpsertInput(
                        markerId = markerId,
                        type = "CLUE",
                        location = MarkerLocation(126.9134, 35.1631)
                    )
                )
        return (result as MarkerWriteResult.Enqueued).outboxId
    }

    private suspend fun appendGpsBatch(context: MarkerWriteContext, vararg pointTimes: Instant): String =
        SearchPathRepository(syncClient = RoomSyncClient(database)).appendPathBatch(
            AppendPathBatchCommand(
                operationId = "operation-gps-${context.incidentId}",
                incidentId = context.incidentId!!,
                opId = context.opId!!,
                accountId = context.accountId!!,
                searchPathId = "search-path-1",
                policePhoneId = context.policePhoneId!!,
                idempotencyKey = "idem-gps-${context.incidentId}",
                sequence = 1_000,
                points = pointTimes.mapIndexed { index, clientTs ->
                    PathPoint(pointId = "point-$index", lon = 126.9134, lat = 35.1631, clientTs = clientTs)
                },
                clockOffsetMs = 0L,
                clockSyncedAt = Instant.now()
            )
        ).outboxId

    private suspend fun savePhoto(
        purpose: MarkerPhotoUploadPurpose,
        markerId: String,
        outboxId: String? = null
    ): MarkerPhotoUploadEntity {
        val upload =
            photoStore().save(
                context = CONTEXT,
                purpose = purpose,
                payload = MarkerPhotoUploadPayload(
                    markerId = markerId,
                    contentType = "image/jpeg",
                    bytes = byteArrayOf(1, 2, 3)
                )
            )!!
        if (outboxId != null) {
            database.markerPhotoUploadDao().linkAttachRequest(upload.uploadId, upload.uploadUrlKey, outboxId)
        }
        return upload
    }

    private suspend fun assertPhotoDeleted(photo: MarkerPhotoUploadEntity) {
        assertNull(database.markerPhotoUploadDao().findById(photo.uploadId))
        assertFalse(File(photo.filePath).exists())
    }

    private suspend fun assertPhotoKept(photo: MarkerPhotoUploadEntity) {
        assertNotNull(database.markerPhotoUploadDao().findById(photo.uploadId))
        assertTrue(File(photo.filePath).exists())
    }

    private suspend fun row(outboxId: String): OutboxEntity = database.outboxDao().findById(outboxId)!!

    private fun photoStore() = MarkerPhotoUploadStore(folder.root, database.markerPhotoUploadDao())

    private companion object {
        val CONTEXT =
            MarkerWriteContext(
                incidentId = incidentIdFixture("precinct-first-001"),
                opId = opIdFixture("precinct-first-001"),
                policePhoneId = policePhoneIdFixture("precinct-001"),
                accountId = "acct-precinct-first"
            )
    }
}
