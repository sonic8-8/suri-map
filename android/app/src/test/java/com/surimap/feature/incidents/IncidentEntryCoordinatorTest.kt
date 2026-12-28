package com.surimap.feature.incidents

import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.network.SuriMapNetworkException
import com.surimap.feature.incidents.data.ActiveDutyShift
import com.surimap.feature.incidents.data.IncidentEntryCoordinator
import com.surimap.feature.incidents.data.IncidentEntryResult
import com.surimap.feature.incidents.data.ResolvedIncidentContext
import com.surimap.ui.navigation.IncidentContext
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class IncidentEntryCoordinatorTest {
    @Test
    fun noReadyVersionBlocksEntryWithoutAskingServer() {
        val result =
            enter(readyVersion = null, manifest = { error("타일이 없으면 서버 버전을 확인하지 않는다") })

        assertEquals(IncidentEntryResult.TilesRequired, result)
    }

    @Test
    fun sameVersionEnters() {
        val result = enter(readyVersion = 3, manifest = { manifest(3) })

        assertEquals(IncidentEntryResult.Entered(CONTEXT), result)
    }

    @Test
    fun newerServerVersionBlocksEntry() {
        val result = enter(readyVersion = 3, manifest = { manifest(4) })

        assertEquals(IncidentEntryResult.TilesRequired, result)
    }

    @Test
    fun lostConnectionEntersWithReadyVersion() {
        val result =
            enter(readyVersion = 3, manifest = { throw SuriMapNetworkException(IOException("network lost")) })

        assertEquals(IncidentEntryResult.Entered(CONTEXT), result)
    }

    @Test
    fun serverErrorEntersWithReadyVersion() {
        listOf(500, 503).forEach { status ->
            assertEquals(
                IncidentEntryResult.Entered(CONTEXT),
                enter(readyVersion = 3, manifest = { SuriMapApiResponse(status, null, null) })
            )
        }
    }

    @Test
    fun unreadableManifestEntersWithReadyVersion() {
        assertEquals(
            IncidentEntryResult.Entered(CONTEXT),
            enter(readyVersion = 3, manifest = { SuriMapApiResponse(200, "", null) })
        )
    }

    @Test
    fun rejectedIncidentIsNotEntered() {
        listOf(401 to "unauthorized", 403 to "incident_access_denied", 410 to "package_purged")
            .forEach { (status, error) ->
                assertEquals(
                    IncidentEntryResult.TilesRequired,
                    enter(readyVersion = 3, manifest = { SuriMapApiResponse(status, null, error) })
                )
            }
    }

    @Test
    fun readyVersionIsEnteredWhenServerHasNoVersionToDownload() {
        assertEquals(
            IncidentEntryResult.Entered(CONTEXT),
            enter(readyVersion = 3, manifest = { SuriMapApiResponse(409, null, "package_manifest_not_ready") })
        )
    }

    @Test
    fun resolvedDutyIsPassedToScreens() {
        val active = CONTEXT.copy(currentDutyShiftId = "duty-1")

        val result =
            enter(
                readyVersion = 3,
                manifest = { manifest(3) },
                resolved = ResolvedIncidentContext(active, ActiveDutyShift.Found)
            )

        assertEquals(IncidentEntryResult.Entered(active), result)
    }

    @Test
    fun changedOperationalPeriodIsNotEntered() {
        val next = IncidentContext(incidentId = "incident-1", currentOpId = "op-2")
        var opened = false

        val result =
            enter(
                readyVersion = 3,
                manifest = { manifest(3) },
                resolved = ResolvedIncidentContext(next, ActiveDutyShift.Unknown, operationalPeriodChanged = true),
                openScreens = { opened = true }
            )

        assertEquals(IncidentEntryResult.OperationalPeriodChanged(next), result)
        assertFalse(opened)
    }

    @Test
    fun contextIsResolvedWhileManifestIsStillLoading() = runBlocking {
        val resolveStarted = CompletableDeferred<Unit>()
        val coordinator =
            IncidentEntryCoordinator(
                readyManifestVersion = { 3 },
                manifest = {
                    resolveStarted.await()
                    manifest(3)
                },
                resolveContext = {
                    resolveStarted.complete(Unit)
                    ResolvedIncidentContext(CONTEXT, ActiveDutyShift.None)
                }
            )

        val result = withTimeoutOrNull(1_000L) { coordinator.enter(CONTEXT) {} }

        assertEquals(IncidentEntryResult.Entered(CONTEXT), result)
    }

    @Test
    fun contextRequestStartsBeforeEntryWaitsForManifest() = runBlocking {
        val calls = mutableListOf<String>()
        val coordinator =
            IncidentEntryCoordinator(
                readyManifestVersion = { 3 },
                manifest = {
                    calls += "manifest"
                    manifest(3)
                },
                resolveContext = {
                    calls += "resolve"
                    ResolvedIncidentContext(CONTEXT, ActiveDutyShift.None)
                }
            )

        coordinator.enter(CONTEXT) {}

        assertEquals(listOf("resolve", "manifest"), calls)
    }

    @Test
    fun screensStayClosedUntilNewerServerVersionIsChecked() = runBlocking {
        val contextResolved = CompletableDeferred<Unit>()
        var opened = false
        val coordinator =
            IncidentEntryCoordinator(
                readyManifestVersion = { 3 },
                manifest = {
                    contextResolved.await()
                    manifest(4)
                },
                resolveContext = {
                    contextResolved.complete(Unit)
                    ResolvedIncidentContext(CONTEXT, ActiveDutyShift.None, operationalPeriodChanged = true)
                }
            )

        val result = withTimeoutOrNull(1_000L) { coordinator.enter(CONTEXT) { opened = true } }

        assertEquals(IncidentEntryResult.TilesRequired, result)
        assertFalse(opened)
    }

    @Test
    fun hiddenMapPreparationStartsBeforeServerAnswersAndDoesNotOpenScreens() = runBlocking {
        val preparationStarted = CompletableDeferred<Unit>()
        var opened = false
        val coordinator =
            IncidentEntryCoordinator(
                readyManifestVersion = { 3 },
                manifest = {
                    preparationStarted.await()
                    manifest(4)
                },
                resolveContext = { ResolvedIncidentContext(CONTEXT, ActiveDutyShift.None) },
                onReadyVersionFound = { preparationStarted.complete(Unit) }
            )

        val result = withTimeoutOrNull(1_000L) { coordinator.enter(CONTEXT) { opened = true } }

        assertEquals(IncidentEntryResult.TilesRequired, result)
        assertFalse(opened)
    }

    @Test
    fun hiddenMapIsNotPreparedWithoutReadyVersion() = runBlocking {
        var preparationStarted = false
        val coordinator =
            IncidentEntryCoordinator(
                readyManifestVersion = { null },
                manifest = { manifest(3) },
                resolveContext = { ResolvedIncidentContext(CONTEXT, ActiveDutyShift.None) },
                onReadyVersionFound = { preparationStarted = true }
            )

        assertEquals(IncidentEntryResult.TilesRequired, coordinator.enter(CONTEXT) {})
        assertFalse(preparationStarted)
    }

    private fun enter(
        readyVersion: Int?,
        manifest: suspend () -> SuriMapApiResponse,
        resolved: ResolvedIncidentContext = ResolvedIncidentContext(CONTEXT, ActiveDutyShift.None),
        openScreens: suspend (IncidentContext) -> Unit = {}
    ): IncidentEntryResult = runBlocking { coordinator(readyVersion, manifest, resolved).enter(CONTEXT, openScreens) }

    private fun coordinator(
        readyVersion: Int?,
        manifest: suspend () -> SuriMapApiResponse,
        resolved: ResolvedIncidentContext = ResolvedIncidentContext(CONTEXT, ActiveDutyShift.None)
    ) = IncidentEntryCoordinator(
        readyManifestVersion = { readyVersion },
        manifest = { manifest() },
        resolveContext = { resolved }
    )

    private fun manifest(version: Int) =
        SuriMapApiResponse(200, """{"manifestId":"manifest","manifestVersion":$version}""", null)

    private companion object {
        val CONTEXT = IncidentContext(incidentId = "incident-1", currentOpId = "op-1")
    }
}
