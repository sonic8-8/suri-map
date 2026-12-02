package com.surimap.feature.outbox

import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.sync.DependencyGroup
import com.surimap.core.sync.LocalWarningCode
import com.surimap.core.sync.LocalWarningMonitor
import com.surimap.core.sync.LocalWarningSignals
import com.surimap.core.sync.PackageAvailability
import com.surimap.core.sync.RoomSyncClient
import com.surimap.feature.marker.data.MarkerLocalRecorder
import com.surimap.feature.marker.data.MarkerLocation
import com.surimap.feature.marker.data.MarkerUpsertInput
import com.surimap.feature.marker.data.MarkerWriteContext
import com.surimap.feature.outbox.data.BlockedOutboxQuery
import com.surimap.feature.outbox.data.BlockedOutboxStateLoader
import com.surimap.feature.outbox.ui.BlockedOutboxUiState
import com.surimap.feature.search.data.SearchMapSessionContext
import com.surimap.feature.search.data.SearchMapStateLoader
import com.surimap.feature.search.ui.SearchLayerKind
import com.surimap.feature.search.ui.SearchMapUiState
import com.surimap.testing.AccountSessionHarness
import com.surimap.testing.AccountSessionHarness.Companion.ACCOUNT_A
import com.surimap.testing.AccountSessionHarness.Companion.ACCOUNT_B
import com.surimap.testing.AccountSessionHarness.Companion.INCIDENT_ID
import com.surimap.testing.AccountSessionHarness.Companion.POLICE_PHONE_ID
import com.surimap.testing.SentRecord
import com.surimap.testing.opIdFixture
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// A가 미전송 기록을 남기고 로그아웃한 업무폰에 B가 로그인했을 때 B의 화면에 나오는 기록을 확인한다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OtherAccountUnsentRecordsTest {
    private val harness = AccountSessionHarness()
    private val outboxDao = harness.database.outboxDao()

    @After
    fun tearDown() {
        harness.close()
    }

    @Test
    fun searchMapHidesUnsentMarkersOfOtherAccount() = runBlocking {
        harness.logIn(ACCOUNT_A)
        recordMarker(ACCOUNT_A)
        harness.switchAccount()
        harness.logIn(ACCOUNT_B)

        val state = searchMap(ACCOUNT_B)

        assertEquals(0, state.markerCount())
        assertEquals(0, state.unsentCount)
        assertNull(state.oldestPendingMinutes)
        assertEquals(0, summary(ACCOUNT_B).normalUnsentCount)
    }

    @Test
    fun finalFailedRecordsAreHiddenFromOtherAccountUntilAuthorLogsInAgain() = runBlocking {
        harness.logIn(ACCOUNT_A)
        harness.setStatus(harness.record(ACCOUNT_A, "a-final"), "FAILED_FINAL")
        harness.switchAccount()
        harness.logIn(ACCOUNT_B)

        assertEquals(0, summary(ACCOUNT_B).finalFailedCount)
        assertFalse(searchMap(ACCOUNT_B).shouldOpenBlockedOutbox)
        assertTrue(blockedOutbox(ACCOUNT_B).blockedItems.isEmpty())

        harness.switchAccount()
        harness.logIn(ACCOUNT_A)

        assertEquals(1, summary(ACCOUNT_A).finalFailedCount)
        assertTrue(searchMap(ACCOUNT_A).shouldOpenBlockedOutbox)
        assertEquals(1, blockedOutbox(ACCOUNT_A).blockedCount)
    }

    @Test
    fun unsentRecordScreenHidesRecordsOfOtherAccount() = runBlocking {
        harness.logIn(ACCOUNT_A)
        harness.record(ACCOUNT_A, "a-pending")
        harness.setStatus(harness.record(ACCOUNT_A, "a-retryable"), "FAILED_RETRYABLE")
        harness.switchAccount()
        harness.logIn(ACCOUNT_B)

        val state = blockedOutbox(ACCOUNT_B)

        assertTrue(state.blockedItems.isEmpty())
        assertNull(state.pendingSummary)
    }

    @Test
    fun localWarningsIgnoreRecordsOfOtherAccount() = runBlocking {
        harness.logIn(ACCOUNT_A)
        repeat(11) { index -> harness.record(ACCOUNT_A, "a-pending-$index") }
        harness.switchAccount()
        harness.logIn(ACCOUNT_B)

        assertEquals(
            setOf(LocalWarningCode.OUTBOX_BACKLOG, LocalWarningCode.OFFLINE_RECORDING),
            localWarnings(ACCOUNT_A)
        )
        assertEquals(emptySet<LocalWarningCode>(), localWarnings(ACCOUNT_B))
        assertNull(summary(ACCOUNT_B).oldestPendingClientRequestedAt)
    }

    @Test
    fun hiddenRecordsOfOtherAccountAreStillSentWithAuthorToken() = runBlocking {
        harness.logIn(ACCOUNT_A)
        val record = harness.record(ACCOUNT_A, "a-pending")
        harness.switchAccount()
        harness.logIn(ACCOUNT_B)

        assertEquals(0, summary(ACCOUNT_B).normalUnsentCount)
        assertEquals(1, outboxDao.observeReplayRowCount(INCIDENT_ID, POLICE_PHONE_ID).first())

        harness.flush()

        assertEquals(listOf(SentRecord(record, ACCOUNT_A)), harness.sent)
        assertEquals("ACKED", harness.status(record))
    }

    @Test
    fun ownRecordsAreVisible() = runBlocking {
        harness.logIn(ACCOUNT_B)
        recordMarker(ACCOUNT_B)
        harness.setStatus(harness.record(ACCOUNT_B, "b-final"), "FAILED_FINAL")

        val state = searchMap(ACCOUNT_B)

        assertEquals(1, state.markerCount())
        assertEquals(1, state.unsentCount)
        assertEquals(1, state.blockedOutboxCount)
        assertEquals(1, blockedOutbox(ACCOUNT_B).blockedCount)
        assertEquals(1, blockedOutbox(ACCOUNT_B).pendingSummary!!.count)
    }

    @Test
    fun recordsWithoutAuthorAreVisibleToLoggedInAccount() = runBlocking {
        recordMarker(authorAccountId = null)
        harness.setStatus(harness.record(null, "legacy-final"), "FAILED_FINAL")
        harness.logIn(ACCOUNT_B)

        val state = searchMap(ACCOUNT_B)

        assertEquals(1, state.markerCount())
        assertEquals(1, state.unsentCount)
        assertEquals(1, state.blockedOutboxCount)
        assertEquals(1, blockedOutbox(ACCOUNT_B).blockedCount)
    }

    @Test
    fun packageInstallationRowsAreHiddenButStillSent() = runBlocking {
        val pending = recordPackageInstallation("package-pending")
        harness.setStatus(recordPackageInstallation("package-final"), "FAILED_FINAL")
        harness.logIn(ACCOUNT_B)

        assertEquals(0, searchMap(ACCOUNT_B).unsentCount)
        assertEquals(0, searchMap(ACCOUNT_B).blockedOutboxCount)
        assertEquals(emptySet<LocalWarningCode>(), localWarnings(ACCOUNT_B))
        assertTrue(blockedOutbox(ACCOUNT_B).blockedItems.isEmpty())
        assertNull(blockedOutbox(ACCOUNT_B).pendingSummary)
        assertEquals(1, outboxDao.observeReplayRowCount(INCIDENT_ID, POLICE_PHONE_ID).first())

        harness.flush()

        assertEquals(listOf(SentRecord(pending, ACCOUNT_B)), harness.sent)
    }

    @Test
    fun replayRowCountCountsOnlyRowsToSendForIncidentAndPhone() = runBlocking {
        harness.record(ACCOUNT_A, "a-pending")
        harness.setStatus(harness.record(ACCOUNT_A, "a-sending"), "SENDING")
        harness.setStatus(harness.record(ACCOUNT_B, "b-retryable"), "FAILED_RETRYABLE")
        harness.setStatus(harness.record(ACCOUNT_A, "a-final"), "FAILED_FINAL")
        harness.setStatus(harness.record(ACCOUNT_A, "a-acked"), "ACKED")
        harness.record(ACCOUNT_A, "other-incident", incidentId = AccountSessionHarness.OTHER_INCIDENT_ID)

        assertEquals(3, outboxDao.observeReplayRowCount(INCIDENT_ID, POLICE_PHONE_ID).first())
        assertEquals(0, outboxDao.observeReplayRowCount(INCIDENT_ID, "other-phone").first())
    }

    private suspend fun recordMarker(authorAccountId: String?) {
        MarkerLocalRecorder(
            syncClient = RoomSyncClient(harness.database),
            localMarkerDao = harness.database.localMarkerDao()
        ).createMarker(
            MarkerWriteContext(INCIDENT_ID, OP_ID, POLICE_PHONE_ID, accountId = authorAccountId),
            MarkerUpsertInput(type = "CLUE", location = MarkerLocation(126.9, 35.1))
        )
    }

    private suspend fun recordPackageInstallation(idempotencyKey: String): String {
        harness.record(authorAccountId = null, idempotencyKey = idempotencyKey)
        val row = outboxDao.findByIdempotencyKey(idempotencyKey)!!
        outboxDao.upsert(row.copy(dependencyGroup = DependencyGroup.PACKAGE_INSTALLATION.name))
        return idempotencyKey
    }

    private suspend fun summary(accountId: String) =
        outboxDao.observeStatusSummary(INCIDENT_ID, POLICE_PHONE_ID, accountId).first()

    private suspend fun searchMap(accountId: String): SearchMapUiState =
        SearchMapStateLoader(
            incidentDetail = { notFound() },
            overallSearchArea = { notFound() },
            opSearchAreas = { _, _ -> notFound() },
            searchPaths = { notFound() },
            initialMarkers = { _, _ -> notFound() },
            outboxSummary = outboxDao::statusSummary,
            pendingMarkers = harness.database.localMarkerDao()::findPendingByIncidentAndPolicePhone
        ).load(
            SearchMapSessionContext(
                incidentId = INCIDENT_ID,
                currentOpId = OP_ID,
                currentDutyShiftId = null,
                policePhoneId = POLICE_PHONE_ID,
                accountId = accountId
            )
        )

    private suspend fun blockedOutbox(accountId: String): BlockedOutboxUiState =
        BlockedOutboxStateLoader(
            rowsByIncident = outboxDao::findVisibleByIncidentId,
            statusSummary = outboxDao::statusSummary
        ).load(BlockedOutboxQuery(INCIDENT_ID, POLICE_PHONE_ID, accountId))

    // 기록을 남기고 2분이 지난 시각의 경고를 계산한다. 지도 패키지와 배터리 경고는 나오지 않는 값으로 둔다.
    private suspend fun localWarnings(accountId: String): Set<LocalWarningCode> {
        val summary = summary(accountId)
        return LocalWarningMonitor().evaluate(
            LocalWarningSignals(
                nowMs = System.currentTimeMillis() + 120_000L,
                batteryPercent = 100,
                batteryCharging = false,
                packageAvailability = PackageAvailability(PackageAvailability.Status.COMPLETE),
                offlineRecordingStartedAtMs = summary.oldestPendingClientRequestedAt,
                lastSuccessfulSyncAtMs = null,
                networkConnected = true,
                pendingOutboxCount = summary.normalUnsentCount
            )
        ).activeWarnings
    }

    private fun SearchMapUiState.markerCount(): Int = layers.count { it.kind == SearchLayerKind.Marker }

    private fun notFound() = SuriMapApiResponse(statusCode = 404, body = null, errorCode = null)

    private companion object {
        val OP_ID = opIdFixture("precinct-first-001")
    }
}
