package com.surimap.core.map

import com.surimap.testing.areaIdFixture
import com.surimap.testing.markerIdFixture
import com.surimap.testing.pathIdFixture
import com.surimap.testing.policePhoneIdFixture
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MapLibreRuntimeMapContractTest {

    @Test
    fun runtimeMapStateUsesCanonicalLocalStyleAndAppHeaders() {
        val state =
            MapLibreRuntimeMapState(
                apiBaseUrl = "https://suri-map.example.com/api",
                styleId = "osm-local",
                accessToken = "token-1",
                policePhoneId = POLICE_PHONE_ID
            )

        val source = state.tileSourceConfig()

        assertEquals("https://suri-map.example.com/tiles/styles/osm-local.json", source.styleUrl)
        assertEquals("APP", source.requestHeaders["X-Client-Channel"])
        assertEquals("Bearer token-1", source.requestHeaders["Authorization"])
        assertEquals(POLICE_PHONE_ID, source.requestHeaders["X-PolicePhone-Id"])
    }

    @Test
    fun runtimeMapStateCarriesInitialBoundsAndGeoJsonOverlays() {
        val state =
            MapLibreRuntimeMapState(
                initialBounds =
                MapLibreViewportBounds(
                    south = 35.052595,
                    west = 126.647507,
                    north = 35.256837,
                    east = 127.017482
                ),
                geometryOverlays =
                listOf(
                    MapLibreGeometryOverlay(
                        id = OVERALL_AREA_ID,
                        kind = MapLibreGeometryOverlayKind.Overall,
                        geoJson =
                        """{"type":"Polygon","coordinates":[[[126.647507,35.052595],""" +
                            """[127.017482,35.052595],[127.017482,35.256837],""" +
                            """[126.647507,35.256837],[126.647507,35.052595]]]}"""
                    )
                )
            )

        assertEquals("35.052595,126.647507,35.256837,127.017482", state.initialBounds!!.signature())
        assertEquals(35.256837, state.initialBounds.toLatLngBounds().latitudeNorth, 0.0)
        assertEquals(126.647507, state.initialBounds.toLatLngBounds().longitudeWest, 0.0)
        assertEquals(OVERALL_AREA_ID, state.geometryOverlays.single().id)
        assertEquals(MapLibreGeometryOverlayKind.Overall, state.geometryOverlays.single().kind)
        assertTrue(state.geometryOverlays.single().signature().contains("Overall:$OVERALL_AREA_ID:false"))
    }

    @Test
    fun pathOverlayKindIsCarriedAsHighlightedLineGeometry() {
        val overlay =
            MapLibreGeometryOverlay(
                id = PATH_ID,
                kind = MapLibreGeometryOverlayKind.Path,
                highlighted = true,
                geoJson = """{"type":"LineString","coordinates":[[126.91,37.51],[126.92,37.52]]}"""
            )
        val source = File("src/main/java/com/surimap/core/map/MapLibreRuntimeMap.kt").readText()

        assertTrue(overlay.signature().contains("Path:$PATH_ID:true"))
        assertTrue(source.contains("supportsFillLayer"))
        assertTrue(source.contains("MapLibreGeometryOverlayKind.Path -> false"))
    }

    @Test
    fun markerOverlayKindIsCarriedAsHighlightedPointGeometry() {
        val overlay =
            MapLibreGeometryOverlay(
                id = MARKER_ID,
                kind = MapLibreGeometryOverlayKind.Marker,
                highlighted = true,
                geoJson = """{"type":"Point","coordinates":[126.91,37.51]}"""
            )
        val source = File("src/main/java/com/surimap/core/map/MapLibreRuntimeMap.kt").readText()

        assertTrue(overlay.signature().contains("Marker:$MARKER_ID:true"))
        assertTrue(source.contains("SymbolLayer("))
        assertTrue(source.contains("supportsMarkerIconLayer"))
        assertTrue(source.contains("kind == MapLibreGeometryOverlayKind.Marker"))
        assertTrue(source.contains("queryRenderedFeatures(point, *markerLayerIds)"))
        assertTrue(source.contains("latestMarkerClick(markerId)"))
    }

    @Test
    fun currentLocationBearingAddsRotatedHeadingIndicatorLayer() {
        val overlay =
            MapLibreGeometryOverlay(
                id = "current-location",
                kind = MapLibreGeometryOverlayKind.CurrentLocation,
                highlighted = true,
                label = "",
                bearingDegrees = 92.0,
                geoJson = """{"type":"Point","coordinates":[126.91,37.51]}"""
            )
        val source = File("src/main/java/com/surimap/core/map/MapLibreRuntimeMap.kt").readText()

        assertTrue(overlay.signature().contains("CurrentLocation:current-location:true::92.0"))
        assertTrue(source.contains("headingLayerId"))
        assertTrue(source.contains("supportsHeadingLayer"))
        assertTrue(source.contains("CURRENT_LOCATION_IMAGE_ID"))
        assertTrue(source.contains("CURRENT_LOCATION_HEADING_IMAGE_ID"))
        assertTrue(source.contains("currentLocationBitmap("))
        assertTrue(source.contains("withHeading = false"))
        assertTrue(source.contains("withHeading = true"))
        assertTrue(source.contains("iconImage(Expression.get(\"currentLocationIcon\"))"))
        assertTrue(source.contains("iconRotate(Expression.get(\"bearingDegrees\"))"))
        assertTrue(source.contains("iconSize(CURRENT_LOCATION_ICON_SIZE)"))
        assertTrue(source.contains("CURRENT_LOCATION_ICON_SIZE = 1.35f"))
        assertTrue(source.contains("MapLibreGeometryOverlayKind.CurrentLocation -> false"))
        assertTrue(source.contains("CURRENT_LOCATION_HEADING_IMAGE_SDF = false"))
        assertTrue(source.contains("removeLayer(\"\$styleId-heading\")"))
    }

    @Test
    fun overlayPaintContractAddsReadableLabelsAndHighContrastHalo() {
        val labeledOverlay =
            MapLibreGeometryOverlay(
                id = MARKER_ID,
                kind = MapLibreGeometryOverlayKind.Marker,
                highlighted = true,
                label = "단서",
                geoJson = """{"type":"Point","coordinates":[126.91,37.51]}"""
            )
        val markerPaint = mapLibreOverlayPaint(MapLibreGeometryOverlayKind.Marker, highlighted = true)
        val pathPaint = mapLibreOverlayPaint(MapLibreGeometryOverlayKind.Path, highlighted = true)
        val source = File("src/main/java/com/surimap/core/map/MapLibreRuntimeMap.kt").readText()
        val searchMapSource = File("src/main/java/com/surimap/feature/search/ui/SearchMapScreen.kt").readText()

        assertTrue(labeledOverlay.signature().contains("Marker:$MARKER_ID:true:단서"))
        assertEquals("#FFFFFF", markerPaint.textHaloColor)
        assertTrue(markerPaint.textHaloWidth >= 1.75f)
        assertTrue(markerPaint.circleStrokeWidth >= 2.0f)
        assertTrue(
            pathPaint.lineWidth > mapLibreOverlayPaint(MapLibreGeometryOverlayKind.Path, highlighted = false).lineWidth
        )
        assertTrue(source.contains("SymbolLayer("))
        assertTrue(source.contains("textField(Expression.get(\"label\"))"))
        assertTrue(source.contains("textFont(SURI_MAP_LABEL_FONT_STACK)"))
        assertTrue(source.contains("Pretendard GOV"))
        assertTrue(source.contains("textHaloColor(paint.textHaloColor)"))
        assertTrue(source.contains("removeLayer(\"\$styleId-label\")"))
        assertTrue(searchMapSource.contains("label = layer.label"))
    }

    @Test
    fun overlayPaintScalesOpacityWithoutRemovingOverlays() {
        val lowOpacityStyle = MapLibreGeometryVisualStyle(opacityScale = 0.3f)

        val areaPaint =
            mapLibreOverlayPaint(
                kind = MapLibreGeometryOverlayKind.Overall,
                highlighted = false,
                visualStyle = lowOpacityStyle
            )
        val pathPaint =
            mapLibreOverlayPaint(
                kind = MapLibreGeometryOverlayKind.Path,
                highlighted = false,
                visualStyle = lowOpacityStyle
            )
        val markerPaint =
            mapLibreOverlayPaint(
                kind = MapLibreGeometryOverlayKind.Marker,
                highlighted = false,
                visualStyle = lowOpacityStyle
            )

        assertEquals(0.036f, areaPaint.fillOpacity, 0.0001f)
        assertEquals(0.282f, pathPaint.lineOpacity, 0.0001f)
        assertEquals(0.288f, markerPaint.circleOpacity, 0.0001f)
        assertTrue(markerPaint.circleRadius > 0f)
    }

    @Test
    fun searchMapScreenUsesRuntimeMapInsteadOfMockCanvas() {
        val source = File("src/main/java/com/surimap/feature/search/ui/SearchMapScreen.kt").readText()

        assertTrue(source.contains("SuriMapLibreMap("))
        assertFalse(source.contains("MockMapCanvas("))
        assertFalse(source.contains("private fun MockMapCanvas"))
    }

    @Test
    fun runtimeMapAppliesGeoJsonSourcesLayersAndInitialCameraBounds() {
        val source = File("src/main/java/com/surimap/core/map/MapLibreRuntimeMap.kt").readText()

        assertTrue(source.contains("GeoJsonSource("))
        assertTrue(source.contains("FillLayer("))
        assertTrue(source.contains("LineLayer("))
        assertTrue(source.contains("CameraUpdateFactory.newLatLngBounds"))
    }

    @Test
    fun runtimeMapReportsCameraIdleViewportBounds() {
        val source = File("src/main/java/com/surimap/core/map/MapLibreRuntimeMap.kt").readText()

        assertTrue(source.contains("onViewportBoundsChanged: (MapLibreViewportBounds) -> Unit"))
        assertTrue(source.contains("addOnCameraIdleListener"))
        assertTrue(source.contains("removeOnCameraIdleListener"))
        assertTrue(source.contains("visibleRegion.latLngBounds"))
        assertTrue(source.contains("toMapLibreViewportBoundsOrNull()"))
    }

    @Test
    fun runtimeMapCanReuseMapViewAcrossIncidentTabNavigation() {
        val source = File("src/main/java/com/surimap/core/map/MapLibreRuntimeMap.kt").readText()
        val appSource = File("src/main/java/com/surimap/ui/SuriMapApp.kt").readText()
        val searchMapSource = File("src/main/java/com/surimap/feature/search/ui/SearchMapScreen.kt").readText()

        assertTrue(source.contains("class MapLibreMapViewHandle"))
        assertTrue(source.contains("fun rememberMapLibreMapViewHandle"))
        assertTrue(source.contains("var appliedStyleUrl: String? = null"))
        assertTrue(source.contains("var appliedOverlaySignature: List<MapLibreGeometryOverlay>? = null"))
        assertTrue(source.contains("var appliedOverlayStyleIds: Set<String> = emptySet()"))
        assertTrue(source.contains("var appliedCameraSignature: String? = null"))
        assertTrue(source.contains("mapViewHandle: MapLibreMapViewHandle? = null"))
        assertTrue(source.contains("activeMapViewHandle = rememberMapLibreMapViewHandle()"))
        assertTrue(source.contains("activeMapViewHandle = mapViewHandle"))
        assertTrue(source.contains("activeMapViewHandle.mapView(context)"))
        assertTrue(source.contains("lifecycleBridge.onStop()"))
        assertTrue(source.contains("activeMapViewHandle.appliedStyleUrl != styleUrl"))
        assertTrue(source.contains("activeMapViewHandle.appliedStyleUrl = styleUrl"))
        assertTrue(source.contains("activeMapViewHandle.appliedOverlaySignature = overlaySignature"))
        assertTrue(source.contains("activeMapViewHandle.appliedCameraSignature = cameraSignature"))
        assertTrue(source.contains("MapLibreMapOptions()"))
        assertTrue(source.contains(".textureMode(true)"))
        assertTrue(source.contains(".foregroundLoadColor(MAP_FOREGROUND_LOAD_COLOR)"))
        assertTrue(source.contains(".setPrefetchesTiles(true)"))
        assertTrue(source.contains("MapView(context, options)"))
        assertTrue(source.contains("offlineTileCache = OfflineTileCache.fromContext(context)"))

        val disposableStart = source.indexOf("DisposableEffect(lifecycle, mapView)")
        val disposableEnd = source.indexOf("AndroidView(", disposableStart)
        val disposableSource = source.substring(disposableStart, disposableEnd)
        val onDisposeSource = disposableSource.substring(disposableSource.indexOf("onDispose {"))
        assertFalse(onDisposeSource.contains("lifecycleBridge.onDestroy()"))

        val composableStart = source.indexOf("fun SuriMapLibreMap(")
        val composableEnd = source.indexOf("    AndroidView(", composableStart)
        val composableStateSource = source.substring(composableStart, composableEnd)
        assertFalse(composableStateSource.contains("var appliedStyleUrl by remember"))
        assertFalse(composableStateSource.contains("var appliedOverlaySignature by remember"))
        assertFalse(composableStateSource.contains("var appliedCameraSignature by remember"))

        assertTrue(
            appSource.contains("rememberMapLibreMapViewHandle(incidentSessionState.incidentContext?.incidentId)")
        )
        assertTrue(appSource.contains("mapViewHandle = searchMapViewHandle"))
        assertTrue(appSource.contains("var searchMapStateByIncident by remember"))
        assertTrue(appSource.contains("cachedSearchMapState ="))
        assertTrue(appSource.contains("onSearchMapStateChanged = { incidentId, state ->"))
        assertTrue(appSource.contains("cachedSearchMapState: SearchMapUiState? = null"))
        assertTrue(appSource.contains("preserveMapContentFrom(searchMapState)"))
        assertFalse(appSource.contains("searchMapState =\n            loader.fallback(sessionContext)"))
        assertTrue(searchMapSource.contains("mapViewHandle: MapLibreMapViewHandle? = null"))
        assertTrue(searchMapSource.contains("mapViewHandle = mapViewHandle"))
    }

    @Test
    fun onlyOverallAreaLabelUsesSourceSeparateFromFillAndLine() {
        MapLibreGeometryOverlayKind.entries.forEach { kind ->
            val overlay = MapLibreGeometryOverlay(id = OVERALL_AREA_ID, kind = kind, geoJson = "{}", label = "이름")

            assertEquals(
                kind.name,
                kind == MapLibreGeometryOverlayKind.Overall,
                overlay.labelSourceId != overlay.sourceId
            )
        }

        val source = File("src/main/java/com/surimap/core/map/MapLibreRuntimeMap.kt").readText()
        assertTrue(source.contains("FillLayer(overlay.fillLayerId, overlay.sourceId)"))
        assertTrue(source.contains("LineLayer(overlay.lineLayerId, overlay.sourceId)"))
        assertTrue(source.contains("SymbolLayer(overlay.labelLayerId, overlay.labelSourceId)"))
    }

    @Test
    fun overallAreaLabelSourceIsUpdatedAndRemovedWithFillAndLineSource() {
        val overlay =
            MapLibreGeometryOverlay(id = OVERALL_AREA_ID, kind = MapLibreGeometryOverlayKind.Overall, geoJson = "{}")
        val source = File("src/main/java/com/surimap/core/map/MapLibreRuntimeMap.kt").readText()
        val upsert =
            source.substringAfter("fun Style.upsertGeometryOverlay(").substringBefore("fun Style.upsertGeoJsonSource(")
        val remove = source.substringAfter("fun Style.removeGeometryOverlays(").substringBefore("\n}\n")

        assertEquals(
            setOf(overlay.sourceId, overlay.labelSourceId),
            geometryOverlaySourceIds(overlay.styleId).toSet()
        )
        assertTrue(upsert.contains("upsertGeoJsonSource(overlay.sourceId, sourceJson)"))
        assertTrue(upsert.contains("upsertGeoJsonSource(overlay.labelSourceId, sourceJson)"))
        // 라벨이 없어지면 레이어를 먼저 지우고 라벨 source를 지운다.
        assertTrue(
            upsert.indexOf("removeLayer(overlay.labelLayerId)") in
                0 until upsert.indexOf("removeSource(overlay.labelSourceId)")
        )
        assertTrue(
            remove.indexOf("removeLayer(\"\$styleId-fill\")") in
                0 until remove.indexOf("geometryOverlaySourceIds(styleId).forEach")
        )
    }

    @Test
    fun preparedMapStaysHiddenUntilScreenIsShownAndIsDiscardedWhenNotOpened() {
        val handle = MapLibreMapViewHandle()

        handle.prepare()
        handle.appliedStyleUrl = STYLE_URL
        assertTrue(handle.preparationAllowed)
        assertNull(handle.screenContent)

        handle.leaveHost()
        assertFalse(handle.preparationAllowed)
        assertNull(handle.appliedStyleUrl)
    }

    @Test
    fun openedMapIsKeptUntilNextEntryCheckFails() {
        val handle = MapLibreMapViewHandle()
        handle.prepare()
        handle.appliedStyleUrl = STYLE_URL
        handle.showScreen(MapLibreMapScreenContent(state = MapLibreRuntimeMapState()))

        handle.hideScreen()
        handle.leaveHost()
        assertFalse(handle.preparationAllowed)
        assertEquals(STYLE_URL, handle.appliedStyleUrl)

        // 수색 차수가 바뀌어 다시 확인했는데 들어갈 수 없으면 버린다.
        handle.prepare()
        handle.leaveHost()
        assertNull(handle.appliedStyleUrl)
    }

    @Test
    fun preparedMapMovesCameraOnlyToPreparedBoundsWithoutTakingAccessibilityFocus() {
        val source = File("src/main/java/com/surimap/core/map/MapLibreRuntimeMap.kt").readText()
        val applyRuntimeState =
            source.substringAfter("fun applyRuntimeState(style: Style) {")
                .substringBefore("if (activeMapViewHandle.appliedStyleUrl != styleUrl)")

        assertTrue(
            applyRuntimeState.indexOf("if (preparing && state.initialBounds == null) return") in
                0 until applyRuntimeState.indexOf("moveCamera(")
        )
        // 가린 동안 맞춘 카메라는 사건 화면이 열리면 열린 화면의 크기로 한 번 다시 맞춘다.
        assertTrue(
            applyRuntimeState.indexOf("if (!preparing && activeMapViewHandle.cameraMovedWhilePreparing)") in
                0 until applyRuntimeState.indexOf("moveCamera(")
        )
        assertTrue(applyRuntimeState.contains("activeMapViewHandle.cameraMovedWhilePreparing = true"))
        assertTrue(source.contains("View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS"))
    }

    @Test
    fun overlaySignatureOfManyLongPathsDoesNotCopyTheirGeometry() {
        val state = MapLibreRuntimeMapState(geometryOverlays = longPaths())

        val signature: Any = state.geometryOverlaySignature()

        // 비교값이 도형 목록 자체이면 geoJson을 복사한 새 문자열이 만들어지지 않는다.
        assertSame(state.geometryOverlays, signature)
    }

    @Test
    fun overlaySignatureChangesOnlyWhenDrawnOverlaysChange() {
        val signature = MapLibreRuntimeMapState(geometryOverlays = longPaths()).geometryOverlaySignature()
        val sameContent = MapLibreRuntimeMapState(geometryOverlays = longPaths()).geometryOverlaySignature()
        val movedPath =
            MapLibreRuntimeMapState(
                geometryOverlays =
                longPaths().mapIndexed { index, overlay ->
                    if (index == 10) overlay.copy(geoJson = overlay.geoJson.replace("126.9", "127.0")) else overlay
                }
            ).geometryOverlaySignature()
        val highlightedPath =
            MapLibreRuntimeMapState(
                geometryOverlays =
                longPaths().mapIndexed { index, overlay ->
                    if (index == 10) overlay.copy(highlighted = !overlay.highlighted) else overlay
                }
            ).geometryOverlaySignature()

        assertEquals(signature, sameContent)
        assertFalse(signature == movedPath)
        assertFalse(signature == highlightedPath)
    }

    // 경로 수와 경로당 좌표 수는 2026-12-02 개발 서버의 광주 무등산 1차 수색(경로 482개, 좌표 339,119개)에 맞춘 값이다.
    private fun longPaths(): List<MapLibreGeometryOverlay> = List(482) { pathIndex ->
        MapLibreGeometryOverlay(
            id = "path-$pathIndex",
            kind = MapLibreGeometryOverlayKind.Path,
            geoJson =
            (0 until 704).joinToString(",", """{"type":"LineString","coordinates":[""", "]}") { pointIndex ->
                "[126.9$pointIndex,35.1$pathIndex]"
            }
        )
    }

    private companion object {
        val POLICE_PHONE_ID = policePhoneIdFixture("1")
        const val STYLE_URL = "https://tiles.example.test/style.json"
        val OVERALL_AREA_ID = areaIdFixture("overall-001")
        val PATH_ID = pathIdFixture("001")
        val MARKER_ID = markerIdFixture("clue-001")
    }
}
