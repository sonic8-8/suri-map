package com.surimap.feature.incidents

import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.network.SuriMapNetworkException
import com.surimap.feature.incidents.data.ActiveDutyShift
import com.surimap.feature.incidents.data.IncidentEntryCoordinator
import com.surimap.feature.incidents.data.IncidentEntryResult
import com.surimap.feature.incidents.data.ResolvedIncidentContext
import com.surimap.ui.navigation.IncidentContext
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class IncidentEntryCoordinatorTest {
    private val startedDuties = mutableListOf<IncidentContext>()

    @Test
    fun noReadyVersionBlocksEntryWithoutAskingServerOrStartingDuty() {
        val result =
            enter(readyVersion = null, manifest = { error("타일이 없으면 서버 버전을 확인하지 않는다") })

        assertEquals(IncidentEntryResult.TilesRequired, result)
        assertTrue(startedDuties.isEmpty())
    }

    @Test
    fun sameVersionEntersAndStartsDuty() {
        val result = enter(readyVersion = 3, manifest = { manifest(3) })

        assertEquals(IncidentEntryResult.Entered(CONTEXT), result)
        assertEquals(listOf(CONTEXT), startedDuties)
    }

    @Test
    fun newerServerVersionBlocksEntryWithoutStartingDuty() {
        val result = enter(readyVersion = 3, manifest = { manifest(4) })

        assertEquals(IncidentEntryResult.TilesRequired, result)
        assertTrue(startedDuties.isEmpty())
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
        assertTrue(startedDuties.isEmpty())
    }

    @Test
    fun readyVersionIsEnteredWhenServerHasNoVersionToDownload() {
        assertEquals(
            IncidentEntryResult.Entered(CONTEXT),
            enter(readyVersion = 3, manifest = { SuriMapApiResponse(409, null, "package_manifest_not_ready") })
        )
    }

    @Test
    fun dutyIsNotStartedWhenScreenDisappearsBeforeEntry() {
        assertThrows(CancellationException::class.java) {
            enter(
                readyVersion = 3,
                manifest = { manifest(3) },
                openScreens = { throw CancellationException("screen disappeared") }
            )
        }

        assertTrue(startedDuties.isEmpty())
    }

    @Test
    fun dutyIsStartedEvenIfCheckingScreenIsDisposedByEntry() =
        runBlocking {
            val job =
                launch {
                    coordinator(readyVersion = 3, manifest = { manifest(3) })
                        .enter(CONTEXT) { currentCoroutineContext().cancel() }
                }

            job.join()

            assertEquals(listOf(CONTEXT), startedDuties)
        }

    @Test
    fun activeDutyIsNotStartedAgain() {
        val active = CONTEXT.copy(currentDutyShiftId = "duty-1")

        val result =
            enter(
                readyVersion = 3,
                manifest = { manifest(3) },
                resolved = ResolvedIncidentContext(active, ActiveDutyShift.Found)
            )

        assertEquals(IncidentEntryResult.Entered(active), result)
        assertTrue(startedDuties.isEmpty())
    }

    @Test
    fun unknownDutyStartsDuty() {
        enter(
            readyVersion = 3,
            manifest = { manifest(3) },
            resolved = ResolvedIncidentContext(CONTEXT, ActiveDutyShift.Unknown)
        )

        assertEquals(listOf(CONTEXT), startedDuties)
    }

    @Test
    fun changedOperationalPeriodIsNotEnteredAndDutyIsNotStarted() {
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
        assertTrue(startedDuties.isEmpty())
    }

    private fun enter(
        readyVersion: Int?,
        manifest: suspend () -> SuriMapApiResponse,
        resolved: ResolvedIncidentContext = ResolvedIncidentContext(CONTEXT, ActiveDutyShift.None),
        openScreens: suspend (IncidentContext) -> Unit = {}
    ): IncidentEntryResult =
        runBlocking { coordinator(readyVersion, manifest, resolved).enter(CONTEXT, openScreens) }

    private fun coordinator(
        readyVersion: Int?,
        manifest: suspend () -> SuriMapApiResponse,
        resolved: ResolvedIncidentContext = ResolvedIncidentContext(CONTEXT, ActiveDutyShift.None)
    ) = IncidentEntryCoordinator(
        readyManifestVersion = { readyVersion },
        manifest = { manifest() },
        resolveContext = { resolved },
        startDuty = {
            yield()
            startedDuties += it
        }
    )

    private fun manifest(version: Int) =
        SuriMapApiResponse(200, """{"manifestId":"manifest","manifestVersion":$version}""", null)

    private companion object {
        val CONTEXT = IncidentContext(incidentId = "incident-1", currentOpId = "op-1")
    }
}
