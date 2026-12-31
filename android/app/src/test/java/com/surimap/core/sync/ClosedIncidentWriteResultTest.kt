package com.surimap.core.sync

import androidx.room.Room
import com.surimap.core.database.SuriMapDatabase
import com.surimap.core.location.GpsLocationFix
import com.surimap.core.operationalperiod.ActiveDuty
import com.surimap.core.operationalperiod.ActiveDutyStore
import com.surimap.feature.handover.data.DutyShiftLocalRecorder
import com.surimap.feature.handover.data.DutyShiftWriteContext
import com.surimap.feature.handover.data.DutyShiftWriteResult
import com.surimap.feature.handover.data.HandoverMemoInput
import com.surimap.feature.handover.data.HandoverMemoLocalRecorder
import com.surimap.feature.handover.data.HandoverWriteContext
import com.surimap.feature.handover.data.HandoverWriteResult
import com.surimap.feature.incidents.data.ActiveDutyShift
import com.surimap.feature.incidents.data.ResolvedIncidentContext
import com.surimap.feature.marker.data.MarkerLocalRecorder
import com.surimap.feature.marker.data.MarkerLocation
import com.surimap.feature.marker.data.MarkerUpsertInput
import com.surimap.feature.marker.data.MarkerWriteContext
import com.surimap.feature.marker.data.MarkerWriteResult
import com.surimap.feature.search.data.SearchAreaBoundaryAlertLocalRecorder
import com.surimap.feature.search.data.SearchDutyCoordinator
import com.surimap.feature.search.data.SearchPathGpsBatchRecorder
import com.surimap.feature.search.data.SearchPathLocalRecorder
import com.surimap.feature.search.data.SearchPathWriteContext
import com.surimap.feature.search.data.SearchPathWriteResult
import com.surimap.feature.search.data.SearchStartResult
import com.surimap.feature.search.domain.AssignedSearchAreaBoundary
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ClosedIncidentWriteResultTest {
    private val database =
        Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), SuriMapDatabase::class.java).build()
    private val syncClient = RoomSyncClient(database)
    private val searchPathRecorder = SearchPathLocalRecorder(syncClient)

    @Before
    fun closeIncident() = runBlocking {
        searchPathRecorder.start(PATH_CONTEXT)
        database.outboxDao().markIncidentClosed(INCIDENT_ID, PHONE_ID, closedAt = 0L)
        Unit
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun markerWriteIsRejected() = runBlocking {
        val result =
            MarkerLocalRecorder(syncClient).updateMarker(
                MarkerWriteContext(INCIDENT_ID, OP_ID, PHONE_ID, ACCOUNT_ID),
                markerId = "marker-1",
                version = 1,
                input = MarkerUpsertInput(location = MarkerLocation(126.9, 35.1), memo = "메모 수정")
            )

        assertTrue(result is MarkerWriteResult.Rejected)
    }

    @Test
    fun handoverMemoWriteIsRejected() = runBlocking {
        val result =
            HandoverMemoLocalRecorder(syncClient).createMemo(
                HandoverWriteContext(INCIDENT_ID, OP_ID, DUTY_ID, PHONE_ID, ACCOUNT_ID),
                HandoverMemoInput("OPERATIONAL_PERIOD", OP_ID, "북측 확인")
            )

        assertTrue(result is HandoverWriteResult.Rejected)
    }

    @Test
    fun dutyShiftWritesAreRejected() = runBlocking {
        val recorder = DutyShiftLocalRecorder(syncClient)

        assertTrue(recorder.start(DUTY_CONTEXT) is DutyShiftWriteResult.Rejected)
        assertTrue(recorder.end(DUTY_CONTEXT) is DutyShiftWriteResult.Rejected)
    }

    @Test
    fun searchPathWritesAreRejected() = runBlocking {
        assertTrue(searchPathRecorder.start(PATH_CONTEXT) is SearchPathWriteResult.Rejected)
        assertTrue(searchPathRecorder.pause(PATH_CONTEXT, PATH_ID) is SearchPathWriteResult.Rejected)
        assertTrue(searchPathRecorder.end(PATH_CONTEXT, PATH_ID) is SearchPathWriteResult.Rejected)
    }

    @Test
    fun boundaryAlertWriteIsRejected() = runBlocking {
        val result =
            SearchAreaBoundaryAlertLocalRecorder(syncClient).outsideAssignedArea(
                context = PATH_CONTEXT,
                boundary = AssignedSearchAreaBoundary(searchAreaId = "area-1", label = "A 구역", geoJson = "{}"),
                searchPathId = PATH_ID,
                fix = fix(0)
            )

        assertTrue(result is SearchPathWriteResult.Rejected)
    }

    @Test
    fun searchDoesNotStartWhenPathStartIsRejected() = runBlocking {
        val activeDuties = ActiveDutyStore(RuntimeEnvironment.getApplication())
        activeDuties.save(ACCOUNT_ID, ActiveDuty(INCIDENT_ID, OP_ID, DUTY_ID))
        val coordinator =
            SearchDutyCoordinator(
                activeDuties = activeDuties,
                outboxDao = database.outboxDao(),
                searchRecordingStateDao = database.searchRecordingStateDao(),
                dutyShiftRecorder = DutyShiftLocalRecorder(syncClient),
                searchPathRecorder = searchPathRecorder,
                stopLocationRecording = {},
                resolveContext = { ResolvedIncidentContext(it, ActiveDutyShift.Unknown) }
            )

        assertEquals(SearchStartResult.Blocked, coordinator.startSearch(DUTY_CONTEXT))
    }

    @Test
    fun rejectedGpsBatchIsNotSavedAgain() = runBlocking {
        val batchRecorder = SearchPathGpsBatchRecorder(searchPathRecorder)
        batchRecorder.recordFix(PATH_CONTEXT, PATH_ID, fix(0))

        val result = batchRecorder.recordFix(PATH_CONTEXT, PATH_ID, fix(10))

        assertTrue(result is SearchPathWriteResult.Rejected)
        assertEquals(0, batchRecorder.pendingPointCount())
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

    private companion object {
        const val INCIDENT_ID = "incident-1"
        const val OP_ID = "op-1"
        const val PATH_ID = "path-1"
        const val DUTY_ID = "duty-1"
        const val PHONE_ID = "phone-1"
        const val ACCOUNT_ID = "account-1"
        val PATH_CONTEXT = SearchPathWriteContext(INCIDENT_ID, OP_ID, ACCOUNT_ID, PHONE_ID)
        val DUTY_CONTEXT = DutyShiftWriteContext(INCIDENT_ID, OP_ID, DUTY_ID, PHONE_ID, ACCOUNT_ID)
    }
}
