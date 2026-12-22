package com.surimap.ui

import com.surimap.feature.search.data.SearchRecordingSessionState
import com.surimap.feature.search.ui.SearchLayerKind
import com.surimap.feature.search.ui.SearchLifecycleStatus
import com.surimap.feature.search.ui.SearchMapLayerUiState
import com.surimap.feature.search.ui.SearchMapUiState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMapActiveSearchPathTest {
    // 근무를 종료하기 전에 저장한 지도 상태다.
    private val cached =
        SearchMapUiState.active().copy(
            activeSearchPathId = "path-ended",
            layers =
            listOf(
                SearchMapLayerUiState(
                    label = "수색 경로",
                    kind = SearchLayerKind.Path,
                    overlayId = "path-ended",
                    highlighted = true
                )
            )
        )

    @Test
    fun cachedActivePathIsNotResumedWhenNotOnDuty() {
        val session = SearchRecordingSessionState()

        val searchPathId = cached.activeSearchPathId(onDuty = false)

        assertEquals(
            SearchLifecycleStatus.Stopped,
            session.displayedLifecycle(cached.lifecycleStatus, searchPathId)
        )
        assertFalse(session.shouldCollectGps(searchPathId))
    }

    @Test
    fun newSearchUsesNewPathWhileCachedPathRemains() {
        val started = SearchRecordingSessionState().start("path-new", nowMs = 1_000L)

        assertEquals("path-new", started.effectiveSearchPathId(cached.activeSearchPathId(onDuty = true)))
    }

    @Test
    fun activePathIsResumedOnDuty() {
        val searchPathId = cached.activeSearchPathId(onDuty = true)

        assertEquals("path-ended", searchPathId)
        assertTrue(SearchRecordingSessionState().shouldCollectGps(searchPathId))
    }

    @Test
    fun dutyEndClearsCachedMapStateOfIncident() {
        val source = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()
        val dutyEnded = source.substringAfter("val onDutyEnded: (String) -> Unit = ", "").substringBefore("\n    }")

        assertTrue(dutyEnded.contains("recordingSession.stop("))
        assertTrue(dutyEnded.contains("searchMapStateByIncident = searchMapStateByIncident - incidentId"))
    }
}
