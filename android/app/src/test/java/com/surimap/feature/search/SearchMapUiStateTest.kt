package com.surimap.feature.search

import com.surimap.core.sync.LocalWarningCode
import com.surimap.core.sync.LocalWarningSnapshot
import com.surimap.core.sync.LocalWarningUiState
import com.surimap.feature.search.ui.SearchLayerKind
import com.surimap.feature.search.ui.SearchLifecycleStatus
import com.surimap.feature.search.ui.SearchMapLayerUiState
import com.surimap.feature.search.ui.SearchMapSyncStatus
import com.surimap.feature.search.ui.SearchMapUiState
import com.surimap.feature.search.ui.SearchMapViewportBounds
import com.surimap.testing.markerIdFixture
import com.surimap.testing.pathIdFixture
import com.surimap.ui.preserveMapContentFrom
import com.surimap.ui.withOverallSearchAreaFrom
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMapUiStateTest {

    @Test
    fun activeSearchAllowsPathAndMarkerWrites() {
        val active = SearchMapUiState.active().copy(bottomPanelExpanded = true)

        assertEquals(SearchLifecycleStatus.Active, active.lifecycleStatus)
        assertTrue(active.canWritePath)
        assertTrue(active.canCreateMarker)
        assertEquals("수색 진행 중", active.lifecycleStatusLabel)
        assertEquals("기록 일시정지", active.primaryActionLabel)
        assertEquals("수색 종료", active.secondaryActionLabel)
        assertFalse(active.visibleText().contains(active.incidentTitle))
        assertFalse(active.visibleText().contains(active.opLabel))
        assertFalse(active.visibleText().contains(active.syncLabel))
        assertTrue(active.visibleText().any { it.contains("마커 생성") })
    }

    @Test
    fun markerCannotBeCreatedWhenNotOnDuty() {
        assertFalse(SearchMapUiState.active().copy(onDuty = false).canCreateMarker)
    }

    @Test
    fun opRequiredBlocksAllMapWritesAndShowsRetryCopy() {
        val opRequired = SearchMapUiState.opRequired().copy(bottomPanelExpanded = true)

        assertEquals(SearchLifecycleStatus.OpRequired, opRequired.lifecycleStatus)
        assertFalse(opRequired.canWritePath)
        assertFalse(opRequired.canCreateMarker)
        assertTrue(opRequired.visibleText().any { it.contains("수색 차수 확인") })
        assertTrue(opRequired.visibleText().any { it.contains("경로·마커 기록 차단") })
    }

    @Test
    fun pausedAndStoppedStatesExposeWriteAvailability() {
        val paused = SearchMapUiState.paused()
        val stopped = SearchMapUiState.stopped()

        assertEquals("수색 재개", paused.primaryActionLabel)
        assertEquals("수색 종료", paused.secondaryActionLabel)
        assertEquals("수색 일시정지", paused.lifecycleStatusLabel)
        assertTrue(paused.canStopSearch)
        assertFalse(paused.canWritePath)
        assertFalse(paused.canCreateMarker)
        assertEquals("수색 시작", stopped.primaryActionLabel)
        assertEquals("수색 종료", stopped.secondaryActionLabel)
        assertEquals("수색 대기", stopped.lifecycleStatusLabel)
        assertFalse(stopped.canStopSearch)
        assertFalse(stopped.canWritePath)
        assertFalse(stopped.canCreateMarker)
    }

    @Test
    fun normalOutboxQueueStaysInSyncChipInsteadOfBlockedQueueRoute() {
        val offline = SearchMapUiState.offline(unsentCount = 12, oldestPendingMinutes = 8)
        val sending = SearchMapUiState.sending(unsentCount = 3)

        assertEquals(SearchMapSyncStatus.Offline, offline.syncStatus)
        assertEquals("미전송 12 · 8분", offline.syncLabel)
        assertFalse(offline.shouldOpenBlockedOutbox)
        assertEquals(SearchMapSyncStatus.Sending, sending.syncStatus)
        assertEquals("전송 중 · 3", sending.syncLabel)
        assertFalse(sending.shouldOpenBlockedOutbox)
    }

    @Test
    fun localWarningsAreVisibleOnSearchMapWithoutOpeningBlockedQueueRoute() {
        val warnings =
            LocalWarningUiState.from(
                LocalWarningSnapshot(
                    setOf(
                        LocalWarningCode.BATTERY_LOW,
                        LocalWarningCode.PACKAGE_MISSING,
                        LocalWarningCode.OFFLINE_RECORDING,
                        LocalWarningCode.OUTBOX_BACKLOG
                    )
                )
            )
        val state = SearchMapUiState.active().copy(localWarnings = warnings)

        assertTrue(state.visibleText().contains("배터리 부족"))
        assertTrue(state.visibleText().contains("지도 패키지 확인 필요"))
        assertTrue(state.visibleText().contains("오프라인 기록 중"))
        assertTrue(state.visibleText().contains("미전송 기록 적체"))
        assertFalse(state.shouldOpenBlockedOutbox)
    }

    @Test
    fun packageMissingWarningUsesTransientToastInsteadOfPersistentBanner() {
        val source = File("src/main/java/com/surimap/feature/search/ui/SearchMapScreen.kt").readText()

        assertTrue(source.contains("state.localWarnings.banners.filterNot { warning ->"))
        assertTrue(source.contains("warning.code == LocalWarningCode.PACKAGE_MISSING"))
        assertTrue(source.contains("persistentLocalWarnings.forEach { warning ->"))
        assertTrue(source.contains("visiblePackageWarning?.let {"))
        assertTrue(source.contains("PoliToast("))
        assertTrue(source.contains("PACKAGE_WARNING_TOAST_TITLE = \"오프라인 지도가 준비되지 않았어요\""))
        assertTrue(source.contains("PACKAGE_WARNING_TOAST_TEXT = \"오프라인 사용 전 다운로드가 필요합니다\""))
        assertTrue(source.contains("title = PACKAGE_WARNING_TOAST_TITLE"))
        assertTrue(source.contains("text = PACKAGE_WARNING_TOAST_TEXT"))
        assertTrue(source.contains("variant = PoliBannerVariant.Warn"))
        assertTrue(source.contains("delay(PACKAGE_WARNING_TOAST_DURATION_MS)"))
        assertFalse(source.contains("actionText = \"확인\""))
        assertFalse(source.contains("state.localWarnings.banners.forEach { warning ->"))
    }

    @Test
    fun mapOverlayControlsUseDesignTokensAndAccessibleToggleCopy() {
        val source = File("src/main/java/com/surimap/feature/search/ui/SearchMapScreen.kt").readText()
        val mainActivity = File("src/main/java/com/surimap/MainActivity.kt").readText()
        val appSource = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()
        val handleIndex = source.indexOf("BottomSheetGrabHandle(\n                    expanded = sheetExpanded")
        val peekIndex = source.indexOf("SearchLifecyclePeekRow(", handleIndex)

        assertTrue(mainActivity.contains("SystemBarStyle.dark(Color.TRANSPARENT)"))
        assertTrue(appSource.contains("contentWindowInsets = WindowInsets(0, 0, 0, 0)"))
        assertTrue(source.contains("MapStatusBarAppearanceEffect()"))
        assertTrue(source.contains("controller.isAppearanceLightStatusBars = true"))
        assertTrue(source.contains("MapToastTopPadding = PoliDimens.Space3"))
        assertTrue(source.contains("BottomSheetCollapsedBottomPadding"))
        assertTrue(source.contains("val mapModifier = Modifier.fillMaxSize()"))
        assertTrue(source.contains("val mapBottomInset ="))
        assertTrue(source.contains("mapBottomInset = mapBottomInset"))
        assertTrue(source.contains("val currentLocationBottomInset ="))
        assertTrue(source.contains("mapBottomInset + PoliDimens.TouchGlove + PoliDimens.Space6"))
        assertTrue(source.contains("bottom = currentLocationBottomInset"))
        assertTrue(source.contains("PoliBgSurface.copy(alpha = MAP_OVERLAY_BUTTON_ALPHA)"))
        assertTrue(handleIndex >= 0)
        assertTrue(peekIndex > handleIndex)
        assertTrue(source.contains("SearchLifecyclePeekRow("))
        assertTrue(source.contains("var stopConfirmVisible by remember { mutableStateOf(false) }"))
        assertTrue(source.contains("onStopSearch = { stopConfirmVisible = true }"))
        assertTrue(source.contains("StopSearchConfirmDialog("))
        assertTrue(source.contains("onConfirmStopSearch = {"))
        assertTrue(source.contains("SearchLifecycleMessage(state = state)"))
        assertTrue(source.contains("onClick = { toggleBottomPanelFromHandle() }"))
        assertTrue(source.contains(".height(PoliDimens.Space6)"))
        assertTrue(source.contains(".width(PoliDimens.BottomSheetHandleWidth)"))
        assertTrue(source.contains(".height(PoliDimens.BottomSheetHandleHeight)"))
        assertTrue(source.contains("role = Role.Button"))
        assertTrue(source.contains("\"수색 정보 펼치기\""))
        assertTrue(source.contains("\"수색 정보 접기\""))
        assertTrue(source.contains("onClick = { toggleBottomPanelFromHandle() }"))
        assertFalse(source.contains("EdgeToggleHandle("))
        assertFalse(source.contains("R.drawable.ic_panel_up"))
        assertFalse(source.contains("R.drawable.ic_panel_down"))
        assertFalse(source.contains("\"상단 메뉴 열기\""))
        assertFalse(source.contains("\"상단 메뉴 접기\""))
        assertFalse(source.contains("\"수색 기록 패널 열기\""))
        assertFalse(source.contains("\"수색 기록 패널 접기\""))
        assertFalse(source.contains("SearchMapHeader("))
        assertFalse(source.contains("private fun SearchMapHeader"))
        assertFalse(source.contains("MapOverlaySurfaceAlpha"))
        assertFalse(source.contains("add(\"상단 정보 표시\")"))
        assertFalse(source.contains("add(incidentTitle)"))
        assertFalse(source.contains("add(opLabel)"))
        assertFalse(source.contains(".fillMaxSize()\n            .statusBarsPadding()"))
        assertFalse(source.contains("private val FloatingHandleFg"))
        assertFalse(source.contains("color = Color.White,\n        contentColor = PoliFgPrimary"))
        assertFalse(source.contains("tint = Color.Unspecified"))
        assertFalse(source.contains("contentDescription = \"상단 메뉴 드래그\""))
        assertFalse(source.contains("contentDescription = \"하단 메뉴 드래그\""))
    }

    @Test
    fun blockedOutboxIsSeparateFromNormalQueueAndHandoverPromptCanEnterP6A() {
        val state = SearchMapUiState.active(
            blockedOutboxCount = 2,
            hasUnreadHandover = true
        )

        assertTrue(state.shouldOpenBlockedOutbox)
        assertTrue(state.showHandoverPrompt)
        assertTrue(state.visibleText().any { it.contains("미전송 2건 처리 불가") })
        assertTrue(state.visibleText().any { it.contains("이전 근무 기록 있음") })
        assertTrue(state.visibleText().any { it.contains("확인") })
        assertFalse(state.visibleText().any { it.contains("추천") })
        assertFalse(state.visibleText().any { it.contains("위험") })
        assertFalse(state.visibleText().any { it.contains("미수색") })
    }

    @Test
    fun searchMapKeepsAssignmentLabelOutOfMapChrome() {
        val assigned =
            SearchMapUiState.active().copy(
                dutyShiftLabel = "DutyShift 00000000-0000-0000-0000-000000000101",
                assignmentLabel = "A팀 담당 구역"
            )
        val unassigned =
            SearchMapUiState.active().copy(
                dutyShiftLabel = "DutyShift 00000000-0000-0000-0000-000000000101",
                assignmentLabel = ""
            )

        assertEquals("A팀 담당 구역", assigned.assignmentDisplayLabel)
        assertFalse(assigned.visibleText().contains("A팀 담당 구역"))
        assertFalse(assigned.visibleText().any { it.contains("DutyShift") })
        assertEquals("담당구역 미배정", unassigned.assignmentDisplayLabel)
        assertFalse(unassigned.visibleText().contains("담당구역 미배정"))
    }

    @Test
    fun activeSearchMapCanOpenHandoverEvenWithoutUnreadPrompt() {
        val state = SearchMapUiState.active(hasUnreadHandover = false).copy(bottomPanelExpanded = true)

        assertFalse(state.showHandoverPrompt)
        assertTrue(state.visibleText().contains("인수인계"))
        assertTrue(state.visibleText().contains("근무현황"))
        assertFalse(state.visibleText().contains("준비중"))
    }

    @Test
    fun appSearchMapRouteOwnsHandoverPromptSeenStateForP5EntryBanner() {
        val source = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()

        val routeIndex = source.indexOf("private fun SearchMapRoute")
        val currentShiftStartedIndex = source.indexOf("currentDutyShiftStartedAt", routeIndex)
        val lastSeenIndex = source.indexOf("lastSeenHandoverAt", routeIndex)
        val promptIndex = source.indexOf("HandoverPromptUiState(", routeIndex)
        val readSeenIndex = source.indexOf("readLastSeenHandoverAt", routeIndex)
        val openHandoverIndex = source.indexOf("fun openHandoverFromSearchMap", routeIndex)
        val writeSeenIndex = source.indexOf("writeLastSeenHandoverAt", openHandoverIndex)
        val navigateIndex =
            source.indexOf("navigateToIncidentTopLevel(PolicePhoneRoute.HandoverSummary)", openHandoverIndex)

        assertTrue(routeIndex >= 0)
        assertTrue(currentShiftStartedIndex > routeIndex)
        assertTrue(lastSeenIndex > routeIndex)
        assertTrue(promptIndex > lastSeenIndex)
        assertTrue(readSeenIndex > routeIndex)
        assertTrue(openHandoverIndex > routeIndex)
        assertTrue(writeSeenIndex > openHandoverIndex)
        assertTrue(navigateIndex > writeSeenIndex)
        assertFalse(source.contains("다음 투입"))
        assertFalse(source.contains("미수색"))
        assertFalse(source.contains("위험도"))
    }

    @Test
    fun serverRefreshFallbackDoesNotClearPreviouslyLoadedMapGeometry() {
        val previous =
            SearchMapUiState.active().copy(
                movementSummary = "경로 1개 표시",
                assignmentLabel = "A팀 담당 구역",
                activeSearchPathId = PATH_ID,
                layers =
                listOf(
                    SearchMapLayerUiState(
                        label = "A팀 담당 구역",
                        kind = SearchLayerKind.Team,
                        overlayId = "team-a",
                        geoJson =
                        """{"type":"Polygon","coordinates":[[[126.91,35.16],[126.92,35.16],[126.92,35.17],[126.91,35.17],[126.91,35.16]]]}"""
                    ),
                    SearchMapLayerUiState(
                        label = "현재 경로",
                        kind = SearchLayerKind.Path,
                        highlighted = true,
                        overlayId = PATH_ID,
                        geoJson = """{"type":"LineString","coordinates":[[126.91,35.16],[126.92,35.17]]}"""
                    )
                )
            )
        val fallback =
            SearchMapUiState.active().copy(
                movementSummary = "경로 기록 대기",
                assignmentLabel = "",
                layers = listOf(SearchMapLayerUiState("담당 구역 확인 중", SearchLayerKind.Team))
            )

        val preserved = fallback.preserveMapContentFrom(previous)

        assertEquals(previous.layers, preserved.layers)
        assertEquals("경로 1개 표시", preserved.movementSummary)
        assertEquals("A팀 담당 구역", preserved.assignmentLabel)
        assertEquals(PATH_ID, preserved.activeSearchPathId)
    }

    @Test
    fun emptyMapShowsOverallSearchAreaAsSoonAsItArrives() {
        val empty =
            SearchMapUiState.opRequired().copy(
                viewportBounds = null,
                layers =
                listOf(
                    SearchMapLayerUiState("전체 수색 구역", SearchLayerKind.Overall),
                    SearchMapLayerUiState("담당 구역 확인 중", SearchLayerKind.Team, highlighted = true)
                )
            )
        val overallBounds = SearchMapViewportBounds(south = 35.05, west = 126.64, north = 35.25, east = 127.01)
        val overallLayer =
            SearchMapLayerUiState(
                label = "전체 수색 구역",
                kind = SearchLayerKind.Overall,
                overlayId = "overall-1",
                geoJson = OVERALL_GEOJSON
            )
        val overallLoaded =
            SearchMapUiState.active().copy(
                viewportBounds = overallBounds,
                layers = listOf(overallLayer, SearchMapLayerUiState("담당 구역 확인 중", SearchLayerKind.Team))
            )

        val shown = empty.withOverallSearchAreaFrom(overallLoaded)

        assertEquals(
            listOf(overallLayer, SearchMapLayerUiState("담당 구역 확인 중", SearchLayerKind.Team, highlighted = true)),
            shown.layers
        )
        assertEquals(overallBounds, shown.viewportBounds)
        assertEquals(empty.copy(layers = shown.layers, viewportBounds = overallBounds), shown)
        assertFalse(shown.canWritePath)
    }

    @Test
    fun mapAlreadyShowingOverallSearchAreaIsNotChangedWhenOverallArrivesAgain() {
        val shown =
            SearchMapUiState.active().copy(
                viewportBounds = SearchMapViewportBounds(south = 35.10, west = 126.70, north = 35.20, east = 126.90),
                layers =
                listOf(
                    SearchMapLayerUiState("전체 수색 구역", SearchLayerKind.Overall, geoJson = OVERALL_GEOJSON),
                    SearchMapLayerUiState(
                        label = "현재 경로",
                        kind = SearchLayerKind.Path,
                        overlayId = PATH_ID,
                        geoJson = """{"type":"LineString","coordinates":[[126.91,35.16],[126.92,35.17]]}"""
                    )
                )
            )
        val overallLoaded =
            SearchMapUiState.active().copy(
                viewportBounds = SearchMapViewportBounds(south = 35.05, west = 126.64, north = 35.25, east = 127.01),
                layers = listOf(SearchMapLayerUiState("전체 수색 구역", SearchLayerKind.Overall, geoJson = OVERALL_GEOJSON))
            )

        assertEquals(shown, shown.withOverallSearchAreaFrom(overallLoaded))
    }

    @Test
    fun appSearchMapRouteConnectsLocalWarningMonitorToActualUiState() {
        val source = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()
        val routeIndex = source.indexOf("private fun SearchMapRoute")
        val monitorIndex = source.indexOf("LocalWarningMonitor()", routeIndex)
        val evaluateIndex = source.indexOf("localWarningMonitor.evaluate(", routeIndex)
        val uiStateIndex = source.indexOf("localWarnings = LocalWarningUiState.from(localWarningSnapshot)", routeIndex)
        val batteryIndex = source.indexOf("ACTION_BATTERY_CHANGED", routeIndex)
        val routeEnd = source.indexOf("\nprivate fun ", routeIndex + 1)
        val packageIndex = source.indexOf(".map(::OfflinePackageInstallationRead)", routeIndex)

        assertTrue(routeIndex >= 0)
        assertTrue(monitorIndex > routeIndex)
        assertTrue(evaluateIndex > monitorIndex)
        assertTrue(uiStateIndex > routeIndex)
        assertTrue(batteryIndex > routeIndex)
        assertTrue(packageIndex in routeIndex until routeEnd)
        assertFalse(source.contains("context.isLocationUsable()"))
    }

    @Test
    fun markerFocusDeeplinkHighlightsTargetMarkerWithoutChangingWriteAvailability() {
        val state =
            SearchMapUiState.active().copy(
                layers =
                listOf(
                    SearchMapLayerUiState(
                        label = "실종자 발견",
                        kind = SearchLayerKind.Marker,
                        highlighted = false,
                        overlayId = MARKER_ID,
                        geoJson = """{"type":"Point","coordinates":[126.91,37.51]}"""
                    )
                )
            ).withFocusedMarker(MARKER_ID)

        assertEquals(MARKER_ID, state.focusedMarkerId)
        assertTrue(state.focusedMarkerLayer!!.highlighted)
        assertEquals(37.509, state.focusedMarkerViewportBounds!!.south, 0.000001)
        assertEquals(126.909, state.focusedMarkerViewportBounds.west, 0.000001)
        assertEquals(37.511, state.focusedMarkerViewportBounds.north, 0.000001)
        assertEquals(126.911, state.focusedMarkerViewportBounds.east, 0.000001)
        assertTrue(state.visibleText().any { it.contains("마커 포커스 · 실종자 발견") })
        assertTrue(state.canCreateMarker)
        assertTrue(state.canWritePath)
    }

    @Test
    fun liveMarkerLayerWithoutFcmFocusCanOpenMarkerDetail() {
        val state =
            SearchMapUiState.active().copy(
                layers =
                listOf(
                    SearchMapLayerUiState(
                        label = "지원 요청",
                        kind = SearchLayerKind.Marker,
                        overlayId = MARKER_ID,
                        geoJson = """{"type":"Point","coordinates":[126.91,37.51]}"""
                    )
                )
            )

        assertEquals(MARKER_ID, state.markerDetailTargetId)
        assertTrue(state.visibleText().contains("마커"))
    }

    @Test
    fun mapChromeCanCollapsePanelWithoutExtraInfoToggle() {
        val state =
            SearchMapUiState.active().copy(
                bottomPanelExpanded = false,
                mapOverlaysVisible = false
            )

        assertFalse(state.bottomPanelExpanded)
        assertFalse(state.mapOverlaysVisible)
        assertTrue(state.visibleText().contains("지도 정보 접힘"))
        assertFalse(state.visibleText().contains("지도 오버레이 숨김"))
        assertFalse(state.visibleText().contains("전체 수색구역"))
        assertFalse(state.visibleText().contains("부대 수색구역"))
        assertFalse(state.visibleText().contains("팀 담당구역"))
        assertFalse(state.visibleText().contains("투명도"))
        assertTrue(state.visibleText().contains("수색 진행 중"))
        assertFalse(state.visibleText().contains("일시정지"))
        assertTrue(state.visibleText().contains("상세"))
        assertFalse(state.visibleText().contains("수색 종료"))
        assertFalse(state.visibleText().contains("인수인계"))
        assertFalse(state.visibleText().contains("마커 생성"))
    }

    @Test
    fun expandedBottomPanelExposesDangerStopActionSeparately() {
        val state = SearchMapUiState.active().copy(bottomPanelExpanded = true)

        assertTrue(state.visibleText().contains("수색 진행 중"))
        assertTrue(state.visibleText().contains("기록 일시정지"))
        assertTrue(state.visibleText().contains("접기"))
        assertTrue(state.visibleText().contains("수색 종료"))
        assertTrue(state.visibleText().contains("근무현황"))
        assertTrue(state.visibleText().contains("투명도"))
    }

    @Test
    fun mapOverlayActionsStayVisibleEvenWhenIncidentHasNoAreaOrMarkerGeometry() {
        val state =
            SearchMapUiState.active().copy(
                layers = emptyList(),
                mapOverlaysVisible = true,
                bottomPanelExpanded = true
            )

        assertFalse(state.canFocusOverallSearchArea)
        assertFalse(state.canFocusUnitSearchArea)
        assertFalse(state.canFocusTeamSearchArea)
        assertFalse(state.canOpenMarkerDetail)
        assertTrue(state.visibleText().contains("투명도"))
        assertFalse(state.visibleText().contains("전체 수색구역"))
        assertFalse(state.visibleText().contains("부대 수색구역"))
        assertFalse(state.visibleText().contains("팀 담당구역"))
    }

    @Test
    fun searchAreaButtonsRecenterViewportAndClearMarkerFocus() {
        val state =
            SearchMapUiState.active().copy(
                focusedMarkerId = MARKER_ID,
                bottomPanelExpanded = true,
                layers =
                listOf(
                    SearchMapLayerUiState(
                        label = "전체 수색 구역",
                        kind = SearchLayerKind.Overall,
                        geoJson =
                        """{"type":"Polygon","coordinates":[[[126.90,35.15],[126.94,35.15],[126.94,35.19],[126.90,35.19],[126.90,35.15]]]}"""
                    ),
                    SearchMapLayerUiState(
                        label = "부대 수색 구역",
                        kind = SearchLayerKind.Unit,
                        geoJson =
                        """{"type":"Polygon","coordinates":[[[126.91,35.16],[126.93,35.16],[126.93,35.18],[126.91,35.18],[126.91,35.16]]]}"""
                    ),
                    SearchMapLayerUiState(
                        label = "단서",
                        kind = SearchLayerKind.Marker,
                        overlayId = MARKER_ID,
                        geoJson = """{"type":"Point","coordinates":[126.905,35.155]}"""
                    )
                )
            )

        val overall = state.centerOnSearchLayer(SearchLayerKind.Overall)
        val unit = state.centerOnSearchLayer(SearchLayerKind.Unit)

        assertNull(overall.focusedMarkerId)
        assertEquals(35.15, overall.viewportBounds!!.south, 0.000001)
        assertEquals(126.90, overall.viewportBounds.west, 0.000001)
        assertEquals(35.19, overall.viewportBounds.north, 0.000001)
        assertEquals(126.94, overall.viewportBounds.east, 0.000001)
        assertNull(unit.focusedMarkerId)
        assertEquals(35.16, unit.viewportBounds!!.south, 0.000001)
        assertEquals(126.91, unit.viewportBounds.west, 0.000001)
        assertEquals(35.18, unit.viewportBounds.north, 0.000001)
        assertEquals(126.93, unit.viewportBounds.east, 0.000001)
        assertTrue(state.canFocusOverallSearchArea)
        assertTrue(state.canFocusUnitSearchArea)
        assertTrue(state.canOpenMarkerDetail)
        assertFalse(state.visibleText().contains("전체 수색구역"))
        assertFalse(state.visibleText().contains("부대 수색구역"))
        assertTrue(state.visibleText().contains("투명도"))
    }

    @Test
    fun multipleUnitAndTeamAreasStillRecenterByOverlayId() {
        val state =
            SearchMapUiState.active().copy(
                layers =
                listOf(
                    SearchMapLayerUiState(
                        label = "1기동대 담당",
                        kind = SearchLayerKind.Unit,
                        overlayId = "unit-1",
                        geoJson =
                        """{"type":"Polygon","coordinates":[[[126.91,35.16],[126.92,35.16],[126.92,35.17],[126.91,35.17],[126.91,35.16]]]}"""
                    ),
                    SearchMapLayerUiState(
                        label = "2기동대 담당",
                        kind = SearchLayerKind.Unit,
                        overlayId = "unit-2",
                        geoJson =
                        """{"type":"Polygon","coordinates":[[[126.93,35.18],[126.94,35.18],[126.94,35.19],[126.93,35.19],[126.93,35.18]]]}"""
                    ),
                    SearchMapLayerUiState(
                        label = "A팀 담당",
                        kind = SearchLayerKind.Team,
                        overlayId = "team-a",
                        geoJson =
                        """{"type":"Polygon","coordinates":[[[126.95,35.20],[126.96,35.20],[126.96,35.21],[126.95,35.21],[126.95,35.20]]]}"""
                    )
                )
            )

        val secondUnit = state.centerOnSearchLayer(SearchLayerKind.Unit, overlayId = "unit-2")
        val team = state.centerOnSearchLayer(SearchLayerKind.Team, overlayId = "team-a")

        assertEquals(35.18, secondUnit.viewportBounds!!.south, 0.000001)
        assertEquals(126.93, secondUnit.viewportBounds.west, 0.000001)
        assertEquals(35.19, secondUnit.viewportBounds.north, 0.000001)
        assertEquals(126.94, secondUnit.viewportBounds.east, 0.000001)
        assertEquals(35.20, team.viewportBounds!!.south, 0.000001)
        assertEquals(126.95, team.viewportBounds.west, 0.000001)
        assertEquals(35.21, team.viewportBounds.north, 0.000001)
        assertEquals(126.96, team.viewportBounds.east, 0.000001)
    }

    private companion object {
        val MARKER_ID = markerIdFixture("person-found-001")
        val PATH_ID = pathIdFixture("001")
        const val OVERALL_GEOJSON =
            """{"type":"Polygon","coordinates":[[[126.64,35.05],[127.01,35.05],[127.01,35.25],[126.64,35.25],[126.64,35.05]]]}"""
    }
}
