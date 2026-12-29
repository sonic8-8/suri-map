package com.surimap.ui.navigation

import com.surimap.testing.dutyShiftIdFixture
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.opIdFixture
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicePhoneNavigationContractTest {
    @Test
    fun routeRegistryContainsAuiT02RoutesInOrder() {
        assertEquals(
            listOf(
                "auth_bootstrap",
                "incident_list",
                "incident_home",
                "offline_package",
                "search_map",
                "work_status",
                "handover_summary",
                "handover_memo",
                "marker_detail",
                "blocked_outbox"
            ),
            PolicePhoneRoutes.all.map { it.route }
        )
    }

    @Test
    fun routeRegistryMatchesDeepLinkNavigationPatterns() {
        assertEquals(
            PolicePhoneRoute.SearchMap,
            PolicePhoneRoutes.fromNavigationRoute("search_map?focusMarkerId={focusMarkerId}")
        )
        assertEquals(PolicePhoneRoute.MarkerDetail, PolicePhoneRoutes.fromNavigationRoute("marker_detail/{markerId}"))
        assertEquals(PolicePhoneRoute.HandoverMemo, PolicePhoneRoutes.fromNavigationRoute("handover_memo"))
        assertNull(PolicePhoneRoutes.fromNavigationRoute("unknown"))
    }

    @Test
    fun bottomNavigationExposesIncidentContextDestinationsOnly() {
        assertEquals(
            listOf("incident_home", "search_map", "handover_summary", "blocked_outbox"),
            PolicePhoneBottomNavigation.items.map { it.route.route }
        )
        assertEquals(listOf("사건", "지도", "인수인계", "미전송"), PolicePhoneBottomNavigation.items.map { it.label })

        assertFalse(PolicePhoneBottomNavigation.shouldShow(PolicePhoneRoute.AuthBootstrap, incidentScreensOpen = true))
        assertFalse(PolicePhoneBottomNavigation.shouldShow(PolicePhoneRoute.IncidentList, incidentScreensOpen = true))
        assertFalse(PolicePhoneBottomNavigation.shouldShow(PolicePhoneRoute.SearchMap, incidentScreensOpen = false))
        assertFalse(
            PolicePhoneBottomNavigation.shouldShow(PolicePhoneRoute.OfflinePackage, incidentScreensOpen = false)
        )
        assertTrue(PolicePhoneBottomNavigation.shouldShow(PolicePhoneRoute.SearchMap, incidentScreensOpen = true))
        assertTrue(PolicePhoneBottomNavigation.shouldShow(PolicePhoneRoute.WorkStatus, incidentScreensOpen = true))
        assertTrue(PolicePhoneBottomNavigation.shouldShow(PolicePhoneRoute.HandoverMemo, incidentScreensOpen = true))
        assertTrue(PolicePhoneBottomNavigation.shouldShow(PolicePhoneRoute.MarkerDetail, incidentScreensOpen = true))
    }

    @Test
    fun everyIncidentScreenExceptPackagePreparationIsGuarded() {
        val source = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()
        val navHost = source.substring(source.indexOf("NavHost("), source.indexOf("PolicePhoneBackPolicyHandler("))
        val guardedRoutes =
            listOf(
                "IncidentHomeRoute(",
                "SearchMapRoute(",
                "HandoverSummaryRoute(",
                "HandoverMemoRoute(",
                "MarkerDetailRoute(",
                "BlockedOutboxRoute("
            )

        guardedRoutes.forEach { route ->
            Regex(Regex.escape(route)).findAll(navHost).forEach { call ->
                val before = navHost.substring(0, call.range.first)
                assertTrue(route, before.trimEnd().endsWith("incidentScreen {"))
            }
            assertTrue(route, navHost.contains(route))
        }
        assertFalse(
            navHost.substring(0, navHost.indexOf("OfflinePackageRoute(")).trimEnd().endsWith("incidentScreen {")
        )
    }

    @Test
    fun entryCheckCoversPreparedMapWithoutComposingIncidentScreen() {
        val source = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()
        val guard = source.section("private fun IncidentEntryGuard(", "private fun rememberIncidentEntryCoordinator(")
        val opened = guard.section("if (incidentSessionState.screensOpen", "return\n")
        val checking = guard.substringAfter("return\n")
        val searchMap = source.section("route = SearchMapDeepLink.RoutePattern", "SearchMapRoute(")

        assertTrue(opened.contains("content()"))
        assertFalse(checking.contains("content()"))
        // 불투명한 Material Surface로 덮으면 아래 지도가 보이지 않고 눌리지도 않는다.
        assertTrue(checking.contains("Surface(modifier = Modifier.fillMaxSize(), color = PoliBgBase)"))
        // 나중에 그리는 확인 화면이 지도를 덮어야 한다.
        assertTrue(searchMap.indexOf("MapLibreMapHost(") in 0 until searchMap.indexOf("incidentScreen {"))
    }

    @Test
    fun packageWarningWaitsUntilInstallationIsRead() {
        val source = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()
        val route = source.section("private fun SearchMapRoute(", "private fun ")

        // 설치 상태를 읽기 전의 null을 "패키지 없음"으로 계산하지 않는다.
        assertTrue(route.contains(".map(::OfflinePackageInstallationRead)"))
        assertTrue(route.contains("(offlinePackageInstallationRead ?: return@LaunchedEffect).installation"))
    }

    @Test
    fun firstIncidentEntryUsesSavedMapStateBeforeScreensOpen() {
        val source = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()

        // 확인 화면이 떠 있는 동안 저장된 지도 상태를 읽는다. 이미 연 사건이면 보던 상태를 쓴다.
        assertTrue(source.contains(").cached(searchRecordingContext) ?: return@LaunchedEffect"))
        assertTrue(
            source.contains(
                "if (incidentId in searchMapStateByIncident || incidentId in searchMapViewportByIncident) return"
            )
        )
        assertTrue(
            source.contains("if (!searchMapViewHandle.preparationAllowed || incidentSessionState.screensOpen) return")
        )
        // 미리 읽은 범위로 가린 지도의 카메라를 옮긴다. 사건 화면을 처음 그릴 때도 그 상태를 쓴다.
        assertTrue(source.contains(".withPreparedViewport(preparedForIncident)"))
        assertTrue(source.contains("val cachedSearchMapState = rememberedSearchMapState ?: preparedForIncident"))
        // 수색 차수가 바뀔 때 이전 도형을 남길지는 메모리에 남은 상태로만 정한다.
        assertTrue(source.contains("keepDrawnOverlays = rememberedSearchMapState != null"))
    }

    @Test
    fun incidentListPreparationAndEntryUseRefreshedTokenOffMainThread() {
        val source = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()
        val entry = source.section(
            "private fun rememberIncidentEntryCoordinator(",
            "private fun rememberIncidentSessionContextResolver("
        )
        val preparation = source.section("private fun OfflinePackageRoute(", "onOpenSearchMap = ")
        val incidentList = source.section(
            "private fun IncidentListRoute(",
            "private fun ManagedPolicePhoneConfig.toPolicePhoneContext("
        )

        listOf(entry, preparation, incidentList).forEach { section ->
            assertTrue(section.contains("remember(context) { EntryCheckAccessTokenProvider(context) }"))
            assertFalse(section.contains("policePhoneContext.accessTokenProvider()"))
        }
        assertTrue(entry.contains("apiClient = slowManifestApiClient(apiBaseUrl)"))
        assertTrue(entry.contains("withContext(Dispatchers.IO) { searchDuty.resolve("))
        assertTrue(preparation.contains("withContext(Dispatchers.IO) { loader?.load() }"))
        assertTrue(incidentList.contains("withContext(Dispatchers.IO) { loader.load() }"))
        assertTrue(
            incidentList.contains("rememberIncidentSessionContextResolver(policePhoneContext, accessTokenProvider)")
        )
        assertTrue(
            Regex("""withContext\(Dispatchers\.IO\) \{\s+contextResolver\.resolve\(""").containsMatchIn(incidentList)
        )
    }

    @Test
    fun bottomNavigationMapsNestedScreensToParentTab() {
        assertEquals(
            PolicePhoneRoute.IncidentHome,
            PolicePhoneBottomNavigation.selectedRouteFor(PolicePhoneRoute.OfflinePackage)
        )
        assertEquals(
            PolicePhoneRoute.SearchMap,
            PolicePhoneBottomNavigation.selectedRouteFor(PolicePhoneRoute.WorkStatus)
        )
        assertEquals(
            PolicePhoneRoute.SearchMap,
            PolicePhoneBottomNavigation.selectedRouteFor(PolicePhoneRoute.MarkerDetail)
        )
        assertEquals(
            PolicePhoneRoute.HandoverSummary,
            PolicePhoneBottomNavigation.selectedRouteFor(PolicePhoneRoute.HandoverMemo)
        )
        assertEquals(
            PolicePhoneRoute.BlockedOutbox,
            PolicePhoneBottomNavigation.selectedRouteFor(PolicePhoneRoute.BlockedOutbox)
        )
        assertNull(PolicePhoneBottomNavigation.selectedRouteFor(PolicePhoneRoute.IncidentList))
    }

    @Test
    fun backNavigationUsesScreenHierarchyInsteadOfVisitHistory() {
        assertNull(PolicePhoneBackNavigation.parentRouteFor(PolicePhoneRoute.IncidentHome))
        assertEquals(
            PolicePhoneRoute.IncidentHome,
            PolicePhoneBackNavigation.parentRouteFor(PolicePhoneRoute.OfflinePackage)
        )
        assertEquals(
            PolicePhoneRoute.IncidentList,
            PolicePhoneBackNavigation.parentRouteFor(PolicePhoneRoute.OfflinePackage, incidentScreensOpen = false)
        )
        assertNull(PolicePhoneBackNavigation.parentRouteFor(PolicePhoneRoute.SearchMap))
        assertEquals(
            PolicePhoneRoute.SearchMap,
            PolicePhoneBackNavigation.parentRouteFor(PolicePhoneRoute.WorkStatus)
        )
        assertNull(PolicePhoneBackNavigation.parentRouteFor(PolicePhoneRoute.HandoverSummary))
        assertNull(PolicePhoneBackNavigation.parentRouteFor(PolicePhoneRoute.BlockedOutbox))
        assertEquals(
            PolicePhoneRoute.HandoverSummary,
            PolicePhoneBackNavigation.parentRouteFor(PolicePhoneRoute.HandoverMemo)
        )
        assertEquals(
            PolicePhoneRoute.SearchMap,
            PolicePhoneBackNavigation.parentRouteFor(PolicePhoneRoute.MarkerDetail)
        )
        assertNull(PolicePhoneBackNavigation.parentRouteFor(PolicePhoneRoute.AuthBootstrap))
        assertNull(PolicePhoneBackNavigation.parentRouteFor(PolicePhoneRoute.IncidentList))
    }

    @Test
    fun incidentTopLevelNavigationCollapsesTabVisitHistory() {
        val source = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()
        val navHostIndex = source.indexOf("NavHost(")
        val backHandlerIndex = source.indexOf("PolicePhoneBackPolicyHandler(", navHostIndex)

        assertTrue(source.contains("navController.navigateToIncidentTopLevel(route)"))
        assertTrue(backHandlerIndex > navHostIndex)
        assertTrue(source.contains("private fun NavHostController.navigateToIncidentHomeRoot()"))
        assertTrue(source.contains("navigate(PolicePhoneRoute.SearchMap.route)"))
        assertTrue(source.contains("if (route != PolicePhoneRoute.SearchMap)"))
        assertTrue(source.contains("popBackStack(PolicePhoneRoute.IncidentHome.route, inclusive = false)"))
        assertTrue(source.contains("popUpTo(PolicePhoneRoute.IncidentList.route)"))
        assertTrue(source.contains("currentRoute == PolicePhoneRoute.HandoverSummary"))
        assertTrue(source.contains("currentRoute == PolicePhoneRoute.WorkStatus"))
        assertTrue(source.contains("currentRoute == PolicePhoneRoute.BlockedOutbox"))
        assertTrue(
            source.contains(
                "onIncidentSupportTabBack = { navController.navigateToIncidentTopLevel(PolicePhoneRoute.SearchMap) }"
            )
        )
        assertTrue(source.contains("else -> onRequestIncidentExit()"))
        assertFalse(source.contains("navigateToIncidentHomeRoot()\n    navigateToSingleTop(route)"))
        assertFalse(source.contains("onBack = { navController.navigateToSingleTop(PolicePhoneRoute.IncidentHome) }"))
        assertFalse(
            source.contains("onOpenSearchMap = { navController.navigateToSingleTop(PolicePhoneRoute.SearchMap) }")
        )
    }

    @Test
    fun incidentTopLevelTabsDoNotExposeAppBarBackButtons() {
        val handoverSource = File("src/main/java/com/surimap/feature/handover/ui/DutyHandoverScreen.kt").readText()
        val outboxSource = File("src/main/java/com/surimap/feature/outbox/ui/BlockedOutboxScreen.kt").readText()

        assertTrue(handoverSource.contains("showBack = false"))
        assertTrue(outboxSource.contains("showBack = false"))
    }

    @Test
    fun searchMapMarkerDetailUsesModalInsteadOfRouteNavigation() {
        val source = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()
        val routeIndex = source.indexOf("private fun SearchMapRoute(")
        val routeEndIndex = source.indexOf("private fun MarkerDetailModal(", routeIndex)
        val searchMapRoute = source.substring(routeIndex, routeEndIndex)

        assertTrue(searchMapRoute.contains("var markerDetailModalId by rememberSaveable"))
        assertTrue(searchMapRoute.contains("markerDetailModalId = markerId"))
        assertTrue(searchMapRoute.contains("MarkerDetailModal("))
        assertFalse(searchMapRoute.contains("MarkerDetailDeepLink.route(markerId)"))
    }

    @Test
    fun incidentSessionHolderClearsIncidentContext() {
        val holder = IncidentSessionState()

        holder.activateIncidentContext(
            IncidentContext(
                incidentId = INCIDENT_ID,
                currentOpId = OP_ID,
                currentDutyShiftId = DUTY_SHIFT_ID
            )
        )
        assertEquals(INCIDENT_ID, holder.incidentContext?.incidentId)

        holder.clearIncidentContext()

        assertNull(holder.incidentContext)
    }

    @Test
    fun policePhoneContextCarriesBootstrapAccessTokenForProtectedAppRequests() {
        val context =
            PolicePhoneContext(
                policePhoneId = "00000000-0000-0000-0000-000000000101",
                apiBaseUrl = "https://suri-map.internal/api",
                tileBaseUrl = "https://suri-map.internal",
                objectStorageBaseUrl = "https://suri-map.internal",
                accessToken = "bootstrap-token-1"
            )

        assertEquals("bootstrap-token-1", context.accessTokenProvider().accessToken())
    }

    @Test
    fun searchMapMarkerFocusRoutePreservesMarkerIdAsDeeplinkArgument() {
        val route = SearchMapDeepLink.markerFocusRoute("mk-person/found 001")

        assertEquals("search_map?focusMarkerId=mk-person%2Ffound+001", route)
        assertEquals("mk-person/found 001", SearchMapDeepLink.focusMarkerIdFromRoute(route))
        assertNull(SearchMapDeepLink.focusMarkerIdFromRoute(PolicePhoneRoute.SearchMap.route))
    }

    @Test
    fun markerDetailRoutePreservesMarkerIdAsPathArgument() {
        val route = MarkerDetailDeepLink.route("mk-person/found 001")

        assertEquals("marker_detail/mk-person%2Ffound%20001", route)
        assertEquals("mk-person/found 001", MarkerDetailDeepLink.markerIdFromRoute(route))
        assertNull(MarkerDetailDeepLink.markerIdFromRoute(PolicePhoneRoute.MarkerDetail.route))
    }

    private fun String.section(start: String, end: String): String {
        assertTrue(start, contains(start))
        return substringAfter(start).substringBefore(end)
    }

    private companion object {
        val INCIDENT_ID = incidentIdFixture("precinct-first-001")
        val OP_ID = opIdFixture("003")
        val DUTY_SHIFT_ID = dutyShiftIdFixture("014")
    }
}
