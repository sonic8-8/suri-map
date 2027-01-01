package com.surimap.feature.outbox

import androidx.room.Room
import com.surimap.core.database.LocalMarkerEntity
import com.surimap.core.database.MarkerPhotoUploadEntity
import com.surimap.core.database.MarkerPhotoUploadPurpose
import com.surimap.core.database.OutboxEntity
import com.surimap.core.database.SuriMapDatabase
import com.surimap.core.network.OutboxRequeueNetworkRequest
import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.network.SuriMapNetworkException
import com.surimap.core.sync.ClockSyncSnapshot
import com.surimap.core.sync.DependencyGroup
import com.surimap.core.sync.HarnessSyncStatus
import com.surimap.core.sync.LocalWriteOperation
import com.surimap.core.sync.OutboxStatus
import com.surimap.core.sync.RoomOutboxRequeue
import com.surimap.core.sync.RoomSyncClient
import com.surimap.feature.marker.data.MarkerPhotoUploadPayload
import com.surimap.feature.marker.data.MarkerPhotoUploadStore
import com.surimap.feature.marker.data.MarkerWriteContext
import com.surimap.feature.outbox.data.BlockedOutboxRetry
import com.surimap.feature.outbox.ui.BlockedOutboxRetryNotice
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.operationIdFixture
import com.surimap.testing.policePhoneIdFixture
import java.io.File
import java.io.IOException
import java.time.Instant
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
class BlockedOutboxRetryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: SuriMapDatabase
    private val requests = mutableListOf<OutboxRequeueNetworkRequest>()
    private val scheduledReplays = mutableListOf<Pair<String, String>>()
    private var sessionExpiredCount = 0
    private var clockSynced = true
    private val calibratedAt = Instant.ofEpochMilli(System.currentTimeMillis())
    private var serverAnswer: suspend () -> SuriMapApiResponse = { accepted(true) }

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
    fun acceptedRetryRequeuesRowAndSchedulesReplay() = runBlocking {
        // given
        saveFailedRow()

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.Requeued, notice)
        assertEquals(OutboxStatus.PENDING.name, row().idempotencyStatus)
        assertEquals(listOf(INCIDENT_ID to POLICE_PHONE_ID), scheduledReplays)
        assertEquals(CALIBRATED_OFFSET_MS, requests.single().clockOffsetMs)
        assertEquals(calibratedAt.toString(), requests.single().clockSyncedAt)
    }

    @Test
    fun networkFailureRequeuesRowAndSchedulesReplayForReconnection() = runBlocking {
        // given
        saveFailedRow()
        clockSynced = false
        serverAnswer = { throw SuriMapNetworkException(IOException("offline")) }

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.WaitingForConnection, notice)
        assertEquals(OutboxStatus.PENDING.name, row().idempotencyStatus)
        assertEquals(listOf(INCIDENT_ID to POLICE_PHONE_ID), scheduledReplays)
    }

    @Test
    fun serverErrorRequeuesRowAsUnconfirmed() = runBlocking {
        // given
        saveFailedRow()
        serverAnswer = { response(503, null) }

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.WaitingForConnection, notice)
        assertEquals(OutboxStatus.PENDING.name, row().idempotencyStatus)
        assertEquals(1, scheduledReplays.size)
        assertEquals(0, sessionExpiredCount)
    }

    @Test
    fun unauthorizedAnswerKeepsRowAndRequestsLogin() = runBlocking {
        // given
        saveFailedRow()
        val before = row()
        serverAnswer = { response(401, null) }

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.LoginRequired, notice)
        assertEquals(before, row())
        assertTrue(scheduledReplays.isEmpty())
        assertEquals(1, sessionExpiredCount)
    }

    @Test
    fun unauthorizedAnswerForClockBlockedRowRequestsLogin() = runBlocking {
        // given
        saveFailedRow(::blockedByClock)
        val before = row()
        clockSynced = false
        serverAnswer = { response(401, null) }

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.LoginRequired, notice)
        assertEquals(before, row())
        assertTrue(scheduledReplays.isEmpty())
        assertEquals(1, sessionExpiredCount)
    }

    @Test
    fun missingPolicePhoneAnswerKeepsRowAsRejected() = runBlocking {
        // given
        saveFailedRow()
        val before = row()
        serverAnswer = { response(400, """{"error":"police_phone_required"}""", "police_phone_required") }

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.ServerRejected, notice)
        assertEquals(before, row())
        assertTrue(scheduledReplays.isEmpty())
        assertEquals(0, sessionExpiredCount)
    }

    @Test
    fun disallowedChannelAnswerKeepsRowAsRejected() = runBlocking {
        // given
        saveFailedRow()
        val before = row()
        serverAnswer = { response(403, """{"error":"channel_not_allowed"}""", "channel_not_allowed") }

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.ServerRejected, notice)
        assertEquals(before, row())
        assertTrue(scheduledReplays.isEmpty())
        assertEquals(0, sessionExpiredCount)
    }

    @Test
    fun acceptedRetryInClosedIncidentRequeuesRecordMadeUntilClose() = runBlocking {
        // given
        saveFailedRow { it.copy(incidentClosedAt = it.clientRequestedAt) }

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.Requeued, notice)
        assertEquals(OutboxStatus.PENDING.name, row().idempotencyStatus)
        assertEquals(listOf(INCIDENT_ID to POLICE_PHONE_ID), scheduledReplays)
        assertEquals(row().clientRequestedAt, Instant.parse(requests.single().recordedAt).toEpochMilli())
    }

    @Test
    fun closedIncidentRejectionDeletesRowAndDraftWithoutSchedulingReplay() = runBlocking {
        // given
        saveFailedRow()
        val outboxId = row().outboxId
        serverAnswer = { incidentClosed() }

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.IncidentClosed, notice)
        assertNull(database.outboxDao().findByOperationId(OPERATION_ID))
        assertNull(database.localWriteDraftDao().findById(outboxId))
        assertTrue(scheduledReplays.isEmpty())
    }

    @Test
    fun closedIncidentRejectionDeletesRowWaitingToBeSent() = runBlocking {
        // given
        saveFailedRow { it.copy(idempotencyStatus = OutboxStatus.PENDING.name) }
        serverAnswer = { incidentClosed() }

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.IncidentClosed, notice)
        assertNull(database.outboxDao().findByOperationId(OPERATION_ID))
    }

    @Test
    fun closedIncidentRejectionDeletesLocalMarkerAndItsPhotos() = runBlocking {
        // given
        saveFailedRow()
        saveLocalMarker("marker-rejected", row().outboxId)
        saveLocalMarker("marker-other", "outbox-other")
        val createPhoto = savePhoto(MarkerPhotoUploadPurpose.CREATE, "marker-rejected")
        val otherPhoto = savePhoto(MarkerPhotoUploadPurpose.CREATE, "marker-other")
        serverAnswer = { incidentClosed() }

        // when
        retry()

        // then
        assertNull(database.localMarkerDao().findById("marker-rejected"))
        assertNull(database.markerPhotoUploadDao().findById(createPhoto.uploadId))
        assertFalse(File(createPhoto.filePath).exists())
        assertNotNull(database.localMarkerDao().findById("marker-other"))
        assertNotNull(database.markerPhotoUploadDao().findById(otherPhoto.uploadId))
        assertTrue(File(otherPhoto.filePath).exists())
    }

    @Test
    fun closedIncidentRejectionDeletesOnlyPhotoOfRejectedAttachRequest() = runBlocking {
        // given
        saveFailedRow()
        val rejected = savePhoto(MarkerPhotoUploadPurpose.ATTACH, "marker-1")
        val other = savePhoto(MarkerPhotoUploadPurpose.ATTACH, "marker-1")
        database.markerPhotoUploadDao().linkAttachRequest(rejected.uploadId, rejected.uploadUrlKey, row().outboxId)
        database.markerPhotoUploadDao().linkAttachRequest(other.uploadId, other.uploadUrlKey, "outbox-other")
        serverAnswer = { incidentClosed() }

        // when
        retry()

        // then
        assertNull(database.markerPhotoUploadDao().findById(rejected.uploadId))
        assertFalse(File(rejected.filePath).exists())
        assertNotNull(database.markerPhotoUploadDao().findById(other.uploadId))
        assertTrue(File(other.filePath).exists())
    }

    @Test
    fun closedIncidentRejectionKeepsRowBeingSent() = runBlocking {
        // given
        saveFailedRow()
        serverAnswer = {
            database.outboxDao().upsert(row().copy(idempotencyStatus = OutboxStatus.SENDING.name))
            incidentClosed()
        }

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.AlreadyHandled, notice)
        assertEquals(OutboxStatus.SENDING.name, row().idempotencyStatus)
    }

    @Test
    fun closedIncidentRejectionKeepsRowAndPhotoAckedDuringRequest() = runBlocking {
        // given
        saveFailedRow()
        val photo = savePhoto(MarkerPhotoUploadPurpose.ATTACH, "marker-1")
        database.markerPhotoUploadDao().linkAttachRequest(photo.uploadId, photo.uploadUrlKey, row().outboxId)
        serverAnswer = {
            database.outboxDao().upsert(row().copy(idempotencyStatus = OutboxStatus.ACKED.name))
            incidentClosed()
        }

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.AlreadyHandled, notice)
        assertEquals(OutboxStatus.ACKED.name, row().idempotencyStatus)
        assertNotNull(database.markerPhotoUploadDao().findById(photo.uploadId))
        assertTrue(File(photo.filePath).exists())
    }

    @Test
    fun clockResyncAnswerKeepsRowAndDoesNotScheduleReplay() = runBlocking {
        // given
        saveFailedRow()
        val before = row()
        serverAnswer = { accepted(false) }

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.ClockResyncRequired, notice)
        assertEquals(before, row())
        assertTrue(scheduledReplays.isEmpty())
    }

    @Test
    fun retryWithoutCalibrationSendsNoClockValues() = runBlocking {
        // given
        saveFailedRow()
        clockSynced = false
        serverAnswer = { accepted(false) }

        // when
        retry()

        // then
        assertNull(requests.single().clockOffsetMs)
        assertNull(requests.single().clockSyncedAt)
    }

    @Test
    fun acceptedRetryStoresNewCalibrationAndReleasesClockBlockedRow() = runBlocking {
        // given
        saveFailedRow(::blockedByClock)

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.Requeued, notice)
        assertEquals(OutboxStatus.PENDING.name, row().idempotencyStatus)
        assertEquals(CALIBRATED_OFFSET_MS, row().clockOffsetMs)
        assertEquals(calibratedAt.toEpochMilli(), row().clockSyncedAt)
        assertEquals("USER_RETRY", row().lastError)
        val candidates =
            database.outboxDao().findReplayCandidates(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                now = System.currentTimeMillis(),
                maxClockSyncAgeMs = 300_000L
            )
        assertEquals(listOf(OPERATION_ID), candidates.map { it.operationId })
    }

    @Test
    fun networkFailureKeepsClockBlockedRowAndAsksForClockResync() = runBlocking {
        // given
        saveFailedRow(::blockedByClock)
        clockSynced = false
        serverAnswer = { throw SuriMapNetworkException(IOException("offline")) }

        // when
        val notice = retry()

        // then
        assertEquals(BlockedOutboxRetryNotice.ClockResyncRequired, notice)
        assertEquals(OutboxStatus.FAILED_RETRYABLE.name, row().idempotencyStatus)
        assertTrue(scheduledReplays.isEmpty())
    }

    private suspend fun retry(): BlockedOutboxRetryNotice = BlockedOutboxRetry(
        outboxDao = database.outboxDao(),
        outboxRequeue = RoomOutboxRequeue(database.outboxDao()),
        photoUploads = photoStore(),
        syncClock = { clockSynced },
        clockSnapshot = {
            if (clockSynced) {
                ClockSyncSnapshot(clockOffsetMs = CALIBRATED_OFFSET_MS, clockSyncedAt = calibratedAt)
            } else {
                ClockSyncSnapshot(clockOffsetMs = 0L, clockSyncedAt = Instant.now())
            }
        },
        requestRequeue = { request ->
            requests += request
            serverAnswer()
        },
        scheduleReplay = { incidentId, policePhoneId -> scheduledReplays += incidentId to policePhoneId },
        onSessionExpired = { sessionExpiredCount += 1 }
    ).retry(OPERATION_ID)

    private suspend fun saveFailedRow(change: (OutboxEntity) -> OutboxEntity = { it }) {
        val now = Instant.ofEpochMilli(System.currentTimeMillis())
        RoomSyncClient(database).enqueue(
            LocalWriteOperation(
                operationId = OPERATION_ID,
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                dependencyGroup = DependencyGroup.PATH,
                sequence = 1L,
                method = "POST",
                endpoint = "/api/search-paths/batch",
                payload = "{}",
                bodyHash = "sha256:manual-retry",
                idempotencyKey = "idem-manual-retry",
                clientTs = now,
                clockOffsetMs = 0L,
                clockSyncedAt = now
            )
        )
        database.outboxDao().upsert(
            change(
                row().copy(
                    idempotencyStatus = OutboxStatus.FAILED_RETRYABLE.name,
                    localMirrorStatus = HarnessSyncStatus.FAILED.name,
                    lastError = "http_503"
                )
            )
        )
    }

    private fun photoStore() = MarkerPhotoUploadStore(folder.root, database.markerPhotoUploadDao())

    private suspend fun savePhoto(purpose: MarkerPhotoUploadPurpose, markerId: String): MarkerPhotoUploadEntity =
        photoStore().save(
            context = MarkerWriteContext(
                incidentId = INCIDENT_ID,
                opId = "op-1",
                policePhoneId = POLICE_PHONE_ID,
                accountId = "account-1"
            ),
            purpose = purpose,
            payload = MarkerPhotoUploadPayload(
                markerId = markerId,
                contentType = "image/jpeg",
                bytes = byteArrayOf(1, 2, 3)
            )
        )!!

    private suspend fun saveLocalMarker(markerId: String, outboxId: String) {
        database.localMarkerDao().upsert(
            LocalMarkerEntity(
                localMarkerId = markerId,
                outboxId = outboxId,
                operationId = "operation-$markerId",
                incidentId = INCIDENT_ID,
                opId = "op-1",
                policePhoneId = POLICE_PHONE_ID,
                type = "CLUE",
                memo = "memo",
                lon = 127.0,
                lat = 37.0,
                syncStatus = HarnessSyncStatus.FAILED.name,
                createdAtMillis = 1L,
                updatedAtMillis = 1L
            )
        )
    }

    private fun blockedByClock(row: OutboxEntity): OutboxEntity = row.copy(
        clockSyncedAt = row.clientRequestedAt - 600_000L,
        lastError = "clock_skew_exceeded_after_resync"
    )

    private suspend fun row(): OutboxEntity = database.outboxDao().findByOperationId(OPERATION_ID)!!

    private fun accepted(accepted: Boolean): SuriMapApiResponse = response(202, """{"accepted":$accepted}""")

    private fun incidentClosed(): SuriMapApiResponse =
        response(409, """{"error":"incident_closed","outboxStatus":"FAILED_FINAL"}""", "incident_closed")

    private fun response(statusCode: Int, body: String?, errorCode: String? = null): SuriMapApiResponse =
        SuriMapApiResponse(statusCode = statusCode, body = body, errorCode = errorCode)

    private companion object {
        const val CALIBRATED_OFFSET_MS = 150L
        val OPERATION_ID = operationIdFixture("manual-retry-001")
        val INCIDENT_ID = incidentIdFixture("precinct-first-001")
        val POLICE_PHONE_ID = policePhoneIdFixture("precinct-car-01")
    }
}
