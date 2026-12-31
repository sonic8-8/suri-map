package com.surimap.feature.search

import androidx.room.Room
import com.surimap.core.database.SuriMapDatabase
import com.surimap.core.location.GpsLocationFix
import com.surimap.core.location.LocationUpdates
import com.surimap.core.location.LocationUpdatesHandle
import com.surimap.core.operationalperiod.ActiveDuty
import com.surimap.core.operationalperiod.ActiveDutyStore
import com.surimap.core.sync.OutboxSender
import com.surimap.core.sync.RoomOutboxReplay
import com.surimap.core.sync.RoomSyncClient
import com.surimap.core.sync.SendResult
import com.surimap.feature.handover.data.DutyShiftLocalRecorder
import com.surimap.feature.handover.data.DutyShiftWriteContext
import com.surimap.feature.handover.data.DutyShiftWriteResult
import com.surimap.feature.handover.data.HandoverMemoInput
import com.surimap.feature.handover.data.HandoverMemoLocalRecorder
import com.surimap.feature.handover.data.HandoverWriteContext
import com.surimap.feature.incidents.data.ActiveDutyShift
import com.surimap.feature.incidents.data.ResolvedIncidentContext
import com.surimap.feature.search.data.SearchDutyCoordinator
import com.surimap.feature.search.data.SearchPathGpsBatchRecorder
import com.surimap.feature.search.data.SearchPathLocalRecorder
import com.surimap.feature.search.data.SearchPathLocationRecorder
import com.surimap.feature.search.data.SearchPathWriteContext
import com.surimap.feature.search.data.SearchStartResult
import com.surimap.ui.navigation.IncidentContext
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SearchDutyCoordinatorTest {
    private val database =
        Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), SuriMapDatabase::class.java).build()
    private val activeDuties = ActiveDutyStore(RuntimeEnvironment.getApplication())
    private val locationScope = CoroutineScope(Dispatchers.IO)
    private val locationUpdates = FakeLocationUpdates()
    private val syncClient = RoomSyncClient(database)
    private val searchPathRecorder = SearchPathLocalRecorder(syncClient)
    private val locationRecorder =
        SearchPathLocationRecorder(locationUpdates, SearchPathGpsBatchRecorder(searchPathRecorder), locationScope)
    private var server: suspend (IncidentContext) -> ResolvedIncidentContext =
        { ResolvedIncidentContext(it, ActiveDutyShift.Unknown) }
    private val coordinator =
        SearchDutyCoordinator(
            activeDuties = activeDuties,
            outboxDao = database.outboxDao(),
            searchRecordingStateDao = database.searchRecordingStateDao(),
            dutyShiftRecorder = DutyShiftLocalRecorder(syncClient),
            searchPathRecorder = searchPathRecorder,
            stopLocationRecording = locationRecorder::stop,
            resolveContext = { server(it) }
        )

    @After
    fun tearDown() {
        locationScope.cancel()
        database.close()
    }

    @Test
    fun incidentWithoutDutyOpensInReadOnlyModeWithoutDutyRequest() = runBlocking {
        serverHasNoDuty()

        val context = coordinator.resolve(CONTEXT_A, ACCOUNT_ID).context

        assertFalse(context.onDuty)
        assertTrue(requests(INCIDENT_A).isEmpty())
    }

    @Test
    fun dutyActiveOnServerOpensOnDutyAfterReinstall() = runBlocking {
        serverHasDuty()

        val context = coordinator.resolve(CONTEXT_A, ACCOUNT_ID).context

        assertEquals(CONTEXT_A.copy(currentDutyShiftId = DUTY_ID, onDuty = true), context)
        assertEquals(ActiveDuty(INCIDENT_A, OP_A, DUTY_ID), activeDuties.find(ACCOUNT_ID))
    }

    @Test
    fun storedDutyIsUsedWhenServerCannotBeReached() = runBlocking {
        activeDuties.save(ACCOUNT_ID, ActiveDuty(INCIDENT_A, OP_A, DUTY_ID))

        val stored = coordinator.resolve(CONTEXT_A, ACCOUNT_ID).context
        val other = coordinator.resolve(CONTEXT_B, ACCOUNT_ID).context

        assertEquals(CONTEXT_A.copy(currentDutyShiftId = DUTY_ID, onDuty = true), stored)
        assertFalse(other.onDuty)
    }

    @Test
    fun recordingSearchStaysOnDutyWhenServerCannotBeReached() = runBlocking {
        searchPathRecorder.start(PATH_CONTEXT_A)

        assertTrue(coordinator.resolve(CONTEXT_A, ACCOUNT_ID).context.onDuty)
    }

    @Test
    fun dutyOfPreviousOperationalPeriodIsNotDutyOfNextOne() = runBlocking {
        activeDuties.save(ACCOUNT_ID, ActiveDuty(INCIDENT_A, OP_A, DUTY_ID))
        serverHasNoDuty()

        val context = coordinator.resolve(CONTEXT_A.copy(currentOpId = "op-a-2"), ACCOUNT_ID).context

        assertFalse(context.onDuty)
        assertNull(activeDuties.find(ACCOUNT_ID))
    }

    @Test
    fun searchStartSavesDutyBeforePath() = runBlocking {
        val result = coordinator.startSearch(WRITE_CONTEXT_A)

        assertTrue(result is SearchStartResult.Started)
        assertEquals(listOf("POST /api/duty-shifts", "POST /api/search-paths"), requests(INCIDENT_A))
        assertEquals("ACTIVE", recordingStatus(INCIDENT_A))
    }

    @Test
    fun unsentDutyStartKeepsIncidentOnDuty() = runBlocking {
        coordinator.startSearch(WRITE_CONTEXT_A)
        serverHasNoDuty()

        assertTrue(coordinator.resolve(CONTEXT_A, ACCOUNT_ID).context.onDuty)
    }

    @Test
    fun dutyStartSentDuringServerCheckKeepsIncidentOnDuty() = runBlocking {
        coordinator.startSearch(WRITE_CONTEXT_A)
        server = { context ->
            // 서버에서 근무가 없다는 응답을 만든 직후에 근무 시작 요청이 저장된다.
            flush(INCIDENT_A)
            ResolvedIncidentContext(context, ActiveDutyShift.None)
        }

        assertTrue(coordinator.resolve(CONTEXT_A, ACCOUNT_ID).context.onDuty)
    }

    @Test
    fun searchStartedAgainDuringDutyDoesNotStartAnotherDuty() = runBlocking {
        activeDuties.save(ACCOUNT_ID, ActiveDuty(INCIDENT_A, OP_A, DUTY_ID))

        val result = coordinator.startSearch(WRITE_CONTEXT_A)

        assertEquals(DUTY_ID, (result as? SearchStartResult.Started)?.duty?.dutyShiftId)
        assertEquals(listOf("POST /api/search-paths"), requests(INCIDENT_A))
    }

    @Test
    fun dutyShiftIdIsKnownAfterDutyStartIsSavedOnServer() = runBlocking {
        coordinator.startSearch(WRITE_CONTEXT_A)
        serverHasDuty()

        val beforeSending = coordinator.savedDuty(CONTEXT_A, ACCOUNT_ID)
        flush(INCIDENT_A)
        val afterSending = coordinator.savedDuty(CONTEXT_A, ACCOUNT_ID)

        assertNull(beforeSending)
        assertEquals(ActiveDuty(INCIDENT_A, OP_A, DUTY_ID), afterSending)
        assertEquals(afterSending, activeDuties.find(ACCOUNT_ID))
    }

    @Test
    fun searchStartIsBlockedWhileOnDutyInOtherIncident() = runBlocking {
        coordinator.startSearch(WRITE_CONTEXT_A)
        val requestsOfA = requests(INCIDENT_A)

        val result = coordinator.startSearch(WRITE_CONTEXT_B)

        assertEquals(SearchStartResult.OnDutyInOtherIncident, result)
        assertTrue(requests(INCIDENT_B).isEmpty())
        assertEquals(requestsOfA, requests(INCIDENT_A))
        assertEquals("ACTIVE", recordingStatus(INCIDENT_A))
        assertEquals(INCIDENT_A, activeDuties.find(ACCOUNT_ID)?.incidentId)
    }

    @Test
    fun searchStartsWhenDutyOfOtherIncidentIsAlreadyEndedOnServer() = runBlocking {
        // 다른 사건이 종료되면 서버에서 그 사건의 근무도 끝난다.
        activeDuties.save(ACCOUNT_ID, ActiveDuty(INCIDENT_A, OP_A, DUTY_ID))
        serverHasNoDuty()

        assertTrue(coordinator.startSearch(WRITE_CONTEXT_B) is SearchStartResult.Started)
        assertEquals(INCIDENT_B, activeDuties.find(ACCOUNT_ID)?.incidentId)
    }

    @Test
    fun dutyEndStopsRecordingAndSendsRemainingPointsPathEndAndDutyEndInOrder() = runBlocking {
        val started = coordinator.startSearch(WRITE_CONTEXT_A) as SearchStartResult.Started
        locationRecorder.start(PATH_CONTEXT_A, started.searchPathId)
        locationUpdates.emit(fix(0))
        locationUpdates.emit(fix(1))
        flush(INCIDENT_A)
        HandoverMemoLocalRecorder(syncClient).createMemo(
            HandoverWriteContext(INCIDENT_A, OP_A, DUTY_ID, PHONE_ID, ACCOUNT_ID),
            HandoverMemoInput("OPERATIONAL_PERIOD", OP_A, "북측 확인")
        )

        val result = coordinator.endDuty(WRITE_CONTEXT_A.copy(dutyShiftId = DUTY_ID))
        val sent = flush(INCIDENT_A)

        assertTrue(result is DutyShiftWriteResult.Enqueued)
        assertTrue(locationUpdates.stopped)
        assertEquals("STOPPED", recordingStatus(INCIDENT_A))
        assertNull(activeDuties.find(ACCOUNT_ID))
        assertEquals(
            listOf(
                "POST /api/handover-memos",
                "POST /api/search-paths/batch",
                "PATCH /api/search-paths/${started.searchPathId}",
                "PATCH /api/duty-shifts/$DUTY_ID"
            ),
            sent
        )
    }

    @Test
    fun endedDutyStaysReadOnlyWhileDutyEndIsNotSent() = runBlocking {
        activeDuties.save(ACCOUNT_ID, ActiveDuty(INCIDENT_A, OP_A, DUTY_ID))
        val ended = coordinator.endDuty(WRITE_CONTEXT_A.copy(dutyShiftId = DUTY_ID))
        serverHasDuty()

        assertTrue(ended is DutyShiftWriteResult.Enqueued)
        assertEquals(CONTEXT_A, coordinator.resolve(CONTEXT_A, ACCOUNT_ID).context)
    }

    @Test
    fun dutyEndWithoutDutyShiftIdKeepsRecording() = runBlocking {
        coordinator.startSearch(WRITE_CONTEXT_A)

        assertEquals(DutyShiftWriteResult.Blocked, coordinator.endDuty(WRITE_CONTEXT_A))
        assertEquals("ACTIVE", recordingStatus(INCIDENT_A))
    }

    @Test
    fun dutyEndInClosedIncidentEndsDutyOnPhone() = runBlocking {
        val started = coordinator.startSearch(WRITE_CONTEXT_A) as SearchStartResult.Started
        locationRecorder.start(PATH_CONTEXT_A, started.searchPathId)
        markIncidentClosedAndDeleteRecordingState(INCIDENT_A)

        val result = coordinator.endDuty(WRITE_CONTEXT_A.copy(dutyShiftId = DUTY_ID))

        assertTrue(result is DutyShiftWriteResult.Rejected)
        assertTrue(locationUpdates.stopped)
        assertNull(activeDuties.find(ACCOUNT_ID))
        assertFalse(coordinator.resolve(CONTEXT_A, ACCOUNT_ID).context.onDuty)
        assertTrue(coordinator.startSearch(WRITE_CONTEXT_B) is SearchStartResult.Started)
    }

    private suspend fun markIncidentClosedAndDeleteRecordingState(incidentId: String) {
        database.outboxDao().markIncidentClosed(incidentId, PHONE_ID, closedAt = 0L)
        database.searchRecordingStateDao().deleteByIncidentId(incidentId)
    }

    private fun serverHasNoDuty() {
        server = { ResolvedIncidentContext(it, ActiveDutyShift.None) }
    }

    private fun serverHasDuty() {
        server = { ResolvedIncidentContext(it.copy(currentDutyShiftId = DUTY_ID), ActiveDutyShift.Found) }
    }

    private suspend fun requests(incidentId: String): List<String> =
        database.outboxDao().findByIncidentId(incidentId).map { "${it.requestMethod} ${it.requestPath}" }

    private suspend fun recordingStatus(incidentId: String): String? =
        database.searchRecordingStateDao().find(ACCOUNT_ID, incidentId)?.lifecycleStatus

    private suspend fun flush(incidentId: String): List<String> {
        val sent = mutableListOf<String>()
        val sender =
            OutboxSender { row ->
                sent += "${row.requestMethod} ${row.requestPath}"
                SendResult.ACKED
            }
        RoomOutboxReplay(database.outboxDao(), sender).flushPending(PHONE_ID, incidentId)
        return sent
    }

    private fun fix(second: Long) = GpsLocationFix(
        lon = 126.97,
        lat = 37.58,
        bearingDegrees = null,
        speedMps = 1.0,
        horizontalAccuracyM = 5,
        capturedAt = Instant.parse("2026-05-11T06:00:00Z").plusSeconds(second),
        elapsedRealtimeNanos = second * 1_000_000_000L
    )

    private class FakeLocationUpdates : LocationUpdates {
        private var listener: ((GpsLocationFix) -> Unit)? = null
        var stopped = false
            private set

        override fun start(onFix: (GpsLocationFix) -> Unit): LocationUpdatesHandle {
            listener = onFix
            return LocationUpdatesHandle { stopped = true }
        }

        fun emit(fix: GpsLocationFix) {
            listener?.invoke(fix)
        }
    }

    private companion object {
        const val INCIDENT_A = "incident-a"
        const val INCIDENT_B = "incident-b"
        const val OP_A = "op-a-1"
        const val OP_B = "op-b-1"
        const val DUTY_ID = "duty-a"
        const val PHONE_ID = "phone-1"
        const val ACCOUNT_ID = "account-1"
        val CONTEXT_A = IncidentContext(INCIDENT_A, OP_A)
        val CONTEXT_B = IncidentContext(INCIDENT_B, OP_B)
        val WRITE_CONTEXT_A = DutyShiftWriteContext(INCIDENT_A, OP_A, null, PHONE_ID, ACCOUNT_ID)
        val WRITE_CONTEXT_B = DutyShiftWriteContext(INCIDENT_B, OP_B, null, PHONE_ID, ACCOUNT_ID)
        val PATH_CONTEXT_A = SearchPathWriteContext(INCIDENT_A, OP_A, ACCOUNT_ID, PHONE_ID)
    }
}
