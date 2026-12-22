package com.surimap.feature.search

import androidx.room.Room
import com.surimap.core.database.SearchMapPathCacheEntity
import com.surimap.core.database.SearchMapPathCacheRevisionEntity
import com.surimap.core.database.SearchMapResponseCacheEntity
import com.surimap.core.database.SearchRecordingStateEntity
import com.surimap.core.database.SuriMapDatabase
import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.sync.DependencyGroup
import com.surimap.core.sync.LocalWriteOperation
import com.surimap.core.sync.RoomSyncClient
import com.surimap.feature.search.data.RoomSearchMapResponseCache
import com.surimap.feature.search.data.RoomSearchRecordingStateStore
import com.surimap.feature.search.data.SearchMapResponseCache
import com.surimap.feature.search.data.SearchMapSessionContext
import com.surimap.feature.search.data.SearchMapStateLoader
import com.surimap.feature.search.ui.SearchLayerKind
import com.surimap.feature.search.ui.SearchMapUiState
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.opIdFixture
import com.surimap.testing.pathIdFixture
import com.surimap.testing.policePhoneIdFixture
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SearchMapStateLoaderRoomTest {
    private lateinit var database: SuriMapDatabase

    @Before
    fun setUp() {
        database =
            Room.inMemoryDatabaseBuilder(
                RuntimeEnvironment.getApplication(),
                SuriMapDatabase::class.java
            ).build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun serverRecordingPathIsStoredForOfflineRelaunch() = runBlocking {
        val loader = serverRecordingPathLoader()

        loader.load(sessionContext())

        val state = database.searchRecordingStateDao().find(ACCOUNT_ID, INCIDENT_ID)
        checkNotNull(state)
        assertEquals(OP_ID, state.opId)
        assertEquals(PATH_ID, state.searchPathId)
        assertEquals("ACTIVE", state.lifecycleStatus)
        assertEquals(STARTED_AT_MS, state.activeStartedAt)
        assertEquals(0L, state.accumulatedElapsed)
    }

    @Test
    fun serverPausedPathIsStoredWithoutActiveStartTime() = runBlocking {
        val loader = serverRecordingPathLoader(status = "PAUSED")

        loader.load(sessionContext())

        val state = database.searchRecordingStateDao().find(ACCOUNT_ID, INCIDENT_ID)
        checkNotNull(state)
        assertEquals("PAUSED", state.lifecycleStatus)
        assertEquals(null, state.activeStartedAt)
        assertEquals(0L, state.accumulatedElapsed)
    }

    @Test
    fun freshServerPauseReplacesPreviousServerRecordingState() = runBlocking {
        database.searchRecordingStateDao().upsert(
            SearchRecordingStateEntity(
                accountId = ACCOUNT_ID,
                incidentId = INCIDENT_ID,
                opId = OP_ID,
                searchPathId = PATH_ID,
                lifecycleStatus = "ACTIVE",
                activeStartedAt = STARTED_AT_MS,
                accumulatedElapsed = 0L,
                updatedAt = 1L
            )
        )
        val loader = serverRecordingPathLoader(status = "PAUSED")

        loader.load(sessionContext())

        val state = database.searchRecordingStateDao().find(ACCOUNT_ID, INCIDENT_ID)
        checkNotNull(state)
        assertEquals("PAUSED", state.lifecycleStatus)
        assertEquals(null, state.activeStartedAt)
        assertEquals(0L, state.accumulatedElapsed)
    }

    @Test
    fun freshServerResponseWithoutActivePathRemovesPreviousServerState() = runBlocking {
        database.searchRecordingStateDao().upsert(activeRecordingState())
        val loader = serverRecordingPathLoader(body = """{"paths":[]}""")

        val state = loader.load(sessionContext())

        assertEquals(null, state.activeSearchPathId)
        assertEquals(null, database.searchRecordingStateDao().find(ACCOUNT_ID, INCIDENT_ID))
    }

    @Test
    fun malformedServerPathListKeepsPreviousServerState() = runBlocking {
        database.searchRecordingStateDao().upsert(activeRecordingState())
        val loader = serverRecordingPathLoader(body = """{"paths":[null]}""")

        loader.load(sessionContext())

        val state = database.searchRecordingStateDao().find(ACCOUNT_ID, INCIDENT_ID)
        checkNotNull(state)
        assertEquals(PATH_ID, state.searchPathId)
        assertEquals("ACTIVE", state.lifecycleStatus)
    }

    @Test
    fun cachedRecordingPathDoesNotCreateRecoveryStateBeforeServerValidation() = runBlocking {
        val cache = cache()
        cache.upsertIfChanged(
            context = sessionContext(),
            source = "search_paths",
            body = recordingPathBody(),
            sourceRevision = "paths-revision-1"
        )
        val loader = serverRecordingPathLoader(responseCache = cache)

        loader.cached(sessionContext())

        assertEquals(null, database.searchRecordingStateDao().find(ACCOUNT_ID, INCIDENT_ID))
    }

    @Test
    fun serverValidatedCacheCreatesRecoveryStateWithoutRefetchingPaths() = runBlocking {
        val cache = cache()
        cache.upsertIfChanged(
            context = sessionContext(),
            source = "search_paths",
            body = recordingPathBody(),
            sourceRevision = "paths-revision-1"
        )
        val loader =
            serverRecordingPathLoader(
                responseCache = cache,
                mapRevisions = {
                    SuriMapApiResponse(
                        statusCode = 200,
                        body =
                        """
                            {"sources":[{"source":"search_paths","revision":"paths-revision-1"}]}
                        """.trimIndent(),
                        errorCode = null
                    )
                },
                searchPaths = { error("validated cache must not refetch paths") }
            )

        loader.load(sessionContext())

        val state = database.searchRecordingStateDao().find(ACCOUNT_ID, INCIDENT_ID)
        checkNotNull(state)
        assertEquals("ACTIVE", state.lifecycleStatus)
    }

    @Test
    fun pendingLocalEndIsNotOverwrittenByServerRecordingState() = runBlocking {
        database.searchRecordingStateDao().upsert(activeRecordingState())
        RoomSyncClient(database).enqueue(
            LocalWriteOperation(
                operationId = "operation-path-end-001",
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                dependencyGroup = DependencyGroup.PATH,
                sequence = 1L,
                method = "PATCH",
                endpoint = "/api/search-paths/$PATH_ID",
                payload = """{"action":"END"}""",
                bodyHash = "sha256:path-end-001",
                idempotencyKey = "idem-path-end-001",
                clientTs = Instant.ofEpochMilli(UPDATED_AT_MS),
                clockOffsetMs = 0L,
                clockSyncedAt = Instant.ofEpochMilli(UPDATED_AT_MS),
                opId = OP_ID,
                entityId = PATH_ID,
                entityType = "search_path",
                accountId = ACCOUNT_ID
            )
        )
        val loader = serverRecordingPathLoader()

        loader.load(sessionContext())

        val state = database.searchRecordingStateDao().find(ACCOUNT_ID, INCIDENT_ID)
        checkNotNull(state)
        assertEquals("STOPPED", state.lifecycleStatus)
    }

    @Test
    fun nextOperationalPeriodDrawsCachedOverallSearchAreaWithoutFetchingAgain() = runBlocking {
        val revisions = mapOf("overall_search_area" to "overall-revision-1")
        mapLoader(revisions = revisions, overallSearchArea = okResponse(OVERALL_AREA_BODY)).load(sessionContext())
        val nextPeriod = sessionContext().copy(currentOpId = "op-next")

        val cached = mapLoader().cached(nextPeriod)
        val loaded = mapLoader(revisions = revisions, overallSearchArea = notFoundResponse()).load(nextPeriod)

        listOf(cached, loaded).forEach { state ->
            assertEquals("overall-001", state!!.layers.single { it.kind == SearchLayerKind.Overall }.overlayId)
        }
    }

    @Test
    fun nextOperationalPeriodReplacesCachedOverallSearchAreaChangedOnServer() = runBlocking {
        cache().upsertIfChanged(sessionContext(), "overall_search_area", OVERALL_AREA_BODY, "overall-revision-1")
        val nextPeriod = sessionContext().copy(currentOpId = "op-next")
        val changedArea = OVERALL_AREA_BODY.replace("overall-001", "overall-002")

        val state =
            mapLoader(
                revisions = mapOf("overall_search_area" to "overall-revision-2"),
                overallSearchArea = okResponse(changedArea)
            ).load(nextPeriod)

        assertEquals("overall-002", state.layers.single { it.kind == SearchLayerKind.Overall }.overlayId)
        assertEquals(changedArea, cache().read(nextPeriod, "overall_search_area"))
    }

    @Test
    fun nextOperationalPeriodDoesNotReuseOtherCachedResponses() = runBlocking {
        cache().upsertIfChanged(sessionContext(), "op_search_areas", TEAM_AREAS_BODY, "areas-revision-1")
        val nextPeriod = sessionContext().copy(currentOpId = "op-next")

        assertEquals(null, cache().read(nextPeriod, "op_search_areas"))
        assertEquals(emptyMap<String, String>(), cache().revisions(nextPeriod))
    }

    @Test
    fun oversizedCacheRowIsDeletedAndMapIsDrawnFromServer() = runBlocking {
        insertOversizedRow(source = "overall_search_area", sourceRevision = "overall-revision-1")
        val loader =
            mapLoader(
                revisions = mapOf("overall_search_area" to "overall-revision-1"),
                overallSearchArea = okResponse(OVERALL_AREA_BODY)
            )

        val state = loader.load(sessionContext())

        assertEquals("overall-001", state.layers.single { it.kind == SearchLayerKind.Overall }.overlayId)
        assertEquals(OVERALL_AREA_BODY, cache().read(sessionContext(), "overall_search_area"))
    }

    @Test
    fun sameRevisionWithoutReadableBodyIsFetchedFromServer() = runBlocking {
        cache().upsertIfChanged(sessionContext(), "live_markers", """{"markers":[]}""", "live-revision-1")
        insertOversizedRow(source = "initial_markers", sourceRevision = "initial-revision-1")
        val loader =
            mapLoader(
                revisions = mapOf("live_markers" to "live-revision-2", "initial_markers" to "initial-revision-1"),
                initialMarkers = { okResponse(manifestBody(assignedAreaId = "area-a")) }
            )

        val state = loader.load(sessionContext())

        assertEquals(
            listOf("marker-001"),
            state.layers.filter {
                it.kind == SearchLayerKind.Marker
            }.map { it.overlayId }
        )
    }

    @Test
    fun responseLargerThanCursorWindowIsDrawnOnEveryOnlineLoadWithoutCaching() = runBlocking {
        val padding = "x".repeat(LARGER_THAN_CURSOR_WINDOW)
        val oversizedArea = OVERALL_AREA_BODY.replaceFirst("{", """{"padding":"$padding",""")
        val loader =
            mapLoader(
                revisions = mapOf("overall_search_area" to "overall-revision-1"),
                overallSearchArea = okResponse(oversizedArea)
            )

        repeat(2) {
            val state = loader.load(sessionContext())

            assertEquals("overall-001", state.layers.single { it.kind == SearchLayerKind.Overall }.overlayId)
            assertEquals(null, cache().read(sessionContext(), "overall_search_area"))
            assertEquals(emptyMap<String, String>(), cache().revisions(sessionContext()))
        }
    }

    @Test
    fun cachedSearchPathsAreDrawnTheSameAsServerResponse() = runBlocking {
        val body =
            listOf("path-b" to "ENDED", "path-a" to "RECORDING", "path-c" to "PAUSED")
                .joinToString(",", """{"paths":[""", "]}") { (pathId, status) ->
                    """
                    {"id":"$pathId","opId":"$OP_ID","accountId":"${if (pathId == "path-a") ACCOUNT_ID else "account-other"}",
                     "status":"$status","startedAt":"2026-05-18T04:53:12.331Z",
                     "geometry":{"type":"LineString","coordinates":[[126.0,37.5123456789],[126.918,37.518]]}}
                    """.trimIndent()
                }
        val fromServer = mapLoader(searchPaths = okResponse(body)).load(sessionContext())

        val fromCache = mapLoader().cached(sessionContext())!!

        val pathKinds = setOf(SearchLayerKind.Path, SearchLayerKind.CurrentLocation)
        assertEquals(
            fromServer.layers.filter { it.kind in pathKinds },
            fromCache.layers.filter { it.kind in pathKinds }
        )
        assertEquals(
            listOf("path-b", "path-a", "path-c"),
            fromCache.layers.filter { it.kind == SearchLayerKind.Path }.map { it.overlayId }
        )
        assertEquals("path-a", fromCache.activeSearchPathId)
        assertEquals(fromServer.movementSummary, fromCache.movementSummary)
    }

    @Test
    fun searchPathLargerThanCursorWindowIsDrawnFromServerOnEveryLoad() = runBlocking {
        val padding = "x".repeat(LARGER_THAN_CURSOR_WINDOW)
        val body =
            """{"paths":[{"id":"$PATH_ID","padding":"$padding","status":"ENDED",
               "geometry":{"type":"LineString","coordinates":[[126.912,37.512],[126.918,37.518]]}}]}"""
        val loader =
            mapLoader(
                revisions = mapOf("search_paths" to "paths-revision-1"),
                searchPaths = okResponse(body)
            )

        repeat(2) {
            val state = loader.load(sessionContext())

            assertEquals(PATH_ID, state.layers.single { it.kind == SearchLayerKind.Path }.overlayId)
        }
    }

    @Test
    fun unreadablePathRowMakesAllSearchPathsFetchedFromServer() = runBlocking {
        val pathDao = database.searchMapPathCacheDao()
        val padding = "x".repeat(LARGER_THAN_CURSOR_WINDOW)
        pathDao.upsert(SearchMapPathCacheEntity(INCIDENT_ID, OP_ID, "path-a", 0, "a", lineStringPath("path-a")))
        pathDao.upsert(SearchMapPathCacheEntity(INCIDENT_ID, OP_ID, "path-b", 1, "b", """{"padding":"$padding"}"""))
        pathDao.upsertRevision(SearchMapPathCacheRevisionEntity(INCIDENT_ID, OP_ID, "paths-revision-1"))
        val offline = mapLoader().load(sessionContext())
        assertEquals(emptyList<String>(), offline.pathIds())

        pathDao.upsert(SearchMapPathCacheEntity(INCIDENT_ID, OP_ID, "path-b", 1, "b", """{"padding":"$padding"}"""))
        pathDao.upsertRevision(SearchMapPathCacheRevisionEntity(INCIDENT_ID, OP_ID, "paths-revision-1"))
        val online =
            mapLoader(
                revisions = mapOf("search_paths" to "paths-revision-1"),
                searchPaths = okResponse("""{"paths":[${lineStringPath("path-a")},${lineStringPath("path-b")}]}""")
            ).load(sessionContext())
        assertEquals(listOf("path-a", "path-b"), online.pathIds())
    }

    @Test
    fun sameRevisionSearchPathsAreReadFromCacheOnlyOnce() = runBlocking {
        cache().upsertIfChanged(
            sessionContext(),
            "search_paths",
            """{"paths":[${lineStringPath("path-a")}]}""",
            "paths-revision-1"
        )
        val cache = PathReadCountingCache(cache())
        val loader =
            mapLoader(
                revisions = mapOf("search_paths" to "paths-revision-1"),
                responseCache = cache
            )

        val first = loader.load(sessionContext())
        assertEquals(1, cache.pathReads)
        val second = loader.load(sessionContext())

        assertEquals(1, cache.pathReads)
        assertEquals(listOf("path-a"), first.pathIds())
        assertEquals(first.layers, second.layers)
    }

    @Test
    fun reusedSearchPathsFollowAreaColorAndPathStatusChanges() = runBlocking {
        val revisions = mutableMapOf("op_search_areas" to "areas-1", "search_paths" to "paths-1")
        var areas = TEAM_AREAS_BODY.replace(""""name":"A팀"""", """"name":"A팀","colorToken":"AREA_GREEN_01"""")
        var paths = """{"paths":[${lineStringPath("path-a", status = "RECORDING")}]}"""
        val loader =
            SearchMapStateLoader(
                incidentDetail = { notFoundResponse() },
                overallSearchArea = { notFoundResponse() },
                opSearchAreas = { _, _ -> okResponse(areas) },
                searchPaths = { okResponse(paths) },
                mapRevisions = { revisionsResponse(revisions) },
                initialMarkers = { _, _ -> notFoundResponse() },
                responseCache = cache()
            )
        val pathColor = { state: SearchMapUiState ->
            state.layers.single { it.kind == SearchLayerKind.Path }.visualStyle?.lineColor
        }
        assertEquals("#22c55e", pathColor(loader.load(sessionContext())))

        areas = areas.replace("AREA_GREEN_01", "AREA_ROSE_01")
        revisions["op_search_areas"] = "areas-2"
        val recolored = loader.load(sessionContext())
        assertEquals("#e11d48", pathColor(recolored))
        assertEquals("path-a", recolored.activeSearchPathId)

        paths = """{"paths":[${lineStringPath("path-a", status = "ENDED")}]}"""
        revisions["search_paths"] = "paths-2"
        val ended = loader.load(sessionContext())
        assertEquals("#e11d48", pathColor(ended))
        assertEquals(null, ended.activeSearchPathId)
    }

    @Test
    fun simultaneousLoadsRunOneAtATime() = runBlocking {
        var running = 0
        var maxRunning = 0
        var loads = 0
        val loader =
            SearchMapStateLoader(
                incidentDetail = {
                    running -= 1
                    notFoundResponse()
                },
                overallSearchArea = { notFoundResponse() },
                opSearchAreas = { _, _ -> notFoundResponse() },
                searchPaths = { notFoundResponse() },
                mapRevisions = {
                    loads += 1
                    running += 1
                    maxRunning = maxOf(maxRunning, running)
                    delay(50)
                    notFoundResponse()
                },
                initialMarkers = { _, _ -> notFoundResponse() }
            )

        List(2) { launch { loader.load(sessionContext()) } }.joinAll()

        assertEquals(2, loads)
        assertEquals(1, maxRunning)
    }

    @Test
    fun initialMarkerCacheKeepsOnlyAssignedAreasAndInitialMarkers() = runBlocking {
        val loader = mapLoader(initialMarkers = { okResponse(manifestBody(assignedAreaId = "area-a")) })

        loader.load(sessionContext())

        val cached = JSONObject(cache().read(sessionContext(), "initial_markers")!!)
        assertEquals(setOf("assignedAreas", "initialMarkers"), cached.keys().asSequence().toSet())
        assertEquals("area-a", cached.getJSONArray("assignedAreas").getJSONObject(0).getString("areaId"))
        assertEquals("marker-001", cached.getJSONArray("initialMarkers").getJSONObject(0).getString("id"))
    }

    @Test
    fun nextAccountOnSamePolicePhoneSeesOnlyItsOwnAssignedAreaHighlighted() = runBlocking {
        val revisions = mapOf("op_search_areas" to "areas-revision-1", "initial_markers" to "initial-revision-1")
        val accountB = sessionContext().copy(accountId = "account-b")
        val loaderFor = { assignedAreaId: String ->
            mapLoader(
                revisions = revisions,
                opSearchAreas = okResponse(TEAM_AREAS_BODY),
                initialMarkers = { okResponse(manifestBody(assignedAreaId)) }
            )
        }
        loaderFor("area-a").load(sessionContext())

        assertEquals(null, mapLoader().cached(accountB))
        val online = loaderFor("area-b").load(accountB)
        val offline = mapLoader().cached(accountB)!!

        listOf(online, offline).forEach { state ->
            val highlighted = state.layers.filter { it.kind == SearchLayerKind.Team && it.highlighted }
            assertEquals(listOf("area-b"), highlighted.map { it.overlayId })
        }
    }

    @Test
    fun assignedAreaStaysHighlightedWhenOversizedAreasAreRedrawn() = runBlocking {
        val loader =
            mapLoader(
                revisions = mapOf("op_search_areas" to "areas-revision-1", "initial_markers" to "initial-revision-1"),
                opSearchAreas = oversizedTeamAreasResponse(),
                initialMarkers = { okResponse(manifestBody(assignedAreaId = "area-b")) }
            )

        repeat(2) {
            val state = loader.load(sessionContext())

            assertEquals(null, cache().read(sessionContext(), "op_search_areas"))
            assertOnlyAssignedArea("area-b", state)
        }
    }

    @Test
    fun assignedAreaStaysHighlightedWhenManifestFailsWhileOversizedAreasAreRedrawn() = runBlocking {
        mapLoader(
            revisions = mapOf("initial_markers" to "initial-revision-1"),
            opSearchAreas = oversizedTeamAreasResponse(),
            initialMarkers = { okResponse(manifestBody(assignedAreaId = "area-b")) }
        ).load(sessionContext())

        val state =
            mapLoader(
                revisions = mapOf("initial_markers" to "initial-revision-2"),
                opSearchAreas = oversizedTeamAreasResponse()
            ).load(sessionContext())

        assertOnlyAssignedArea("area-b", state)
    }

    @Test
    fun cachedLiveMarkersStayDrawnWhenAssignedAreaIsHighlightedAgain() = runBlocking {
        val liveMarkers =
            """{"markers":[{"id":"live-001","type":"CLUE","status":"ACTIVE","location":{"type":"Point","coordinates":[126.92,37.52]}}]}"""
        cache().upsertIfChanged(sessionContext(), "live_markers", liveMarkers, "live-revision-1")
        val loader =
            mapLoader(
                revisions = mapOf("live_markers" to "live-revision-2", "initial_markers" to "initial-revision-1"),
                opSearchAreas = oversizedTeamAreasResponse(),
                initialMarkers = { okResponse(manifestBody(assignedAreaId = "area-b")) }
            )
        loader.load(sessionContext())

        val state = loader.load(sessionContext())

        assertOnlyAssignedArea("area-b", state)
        assertEquals(listOf("live-001"), state.layers.filter { it.kind == SearchLayerKind.Marker }.map { it.overlayId })
    }

    private fun assertOnlyAssignedArea(areaId: String, state: SearchMapUiState) {
        val teamLayers = state.layers.filter { it.kind == SearchLayerKind.Team }
        assertEquals(listOf("area-a", "area-b"), teamLayers.map { it.overlayId })
        assertEquals(listOf(areaId), teamLayers.filter { it.highlighted }.map { it.overlayId })
        assertEquals(listOf(areaId), teamLayers.filter { it.assignedToCurrentPhone }.map { it.overlayId })
    }

    private fun oversizedTeamAreasResponse(): SuriMapApiResponse =
        okResponse(TEAM_AREAS_BODY.replaceFirst("{", """{"padding":"${"x".repeat(LARGER_THAN_CURSOR_WINDOW)}","""))

    private fun cache() = RoomSearchMapResponseCache(database)

    private class PathReadCountingCache(private val delegate: SearchMapResponseCache) :
        SearchMapResponseCache by delegate {
        var pathReads = 0

        override suspend fun readPaths(context: SearchMapSessionContext, onPath: (String) -> Unit): Boolean {
            pathReads += 1
            return delegate.readPaths(context, onPath)
        }
    }

    private fun SearchMapUiState.pathIds(): List<String?> =
        layers.filter { it.kind == SearchLayerKind.Path }.map { it.overlayId }

    private fun lineStringPath(id: String, status: String = "ENDED"): String =
        """{"id":"$id","accountId":"$ACCOUNT_ID","status":"$status",""" +
            """"geometry":{"type":"LineString","coordinates":[[126.912,37.512],[126.918,37.518]]}}"""

    private fun revisionsResponse(revisions: Map<String, String>): SuriMapApiResponse = okResponse(
        revisions.entries.joinToString(",", """{"sources":[""", "]}") { (source, revision) ->
            """{"source":"$source","revision":"$revision"}"""
        }
    )

    private suspend fun insertOversizedRow(source: String, sourceRevision: String) {
        database.searchMapResponseCacheDao().upsert(
            SearchMapResponseCacheEntity(
                incidentId = INCIDENT_ID,
                opId = OP_ID,
                accountId = ACCOUNT_ID,
                source = source,
                bodyHash = "sha256:oversized",
                sourceRevision = sourceRevision,
                bodyJson = """{"id":"oversized","padding":"${"x".repeat(LARGER_THAN_CURSOR_WINDOW)}"}""",
                updatedAt = 1L
            )
        )
    }

    private fun mapLoader(
        revisions: Map<String, String> = emptyMap(),
        overallSearchArea: SuriMapApiResponse = notFoundResponse(),
        opSearchAreas: SuriMapApiResponse = notFoundResponse(),
        searchPaths: SuriMapApiResponse = notFoundResponse(),
        initialMarkers: () -> SuriMapApiResponse = ::notFoundResponse,
        responseCache: SearchMapResponseCache = cache()
    ): SearchMapStateLoader = SearchMapStateLoader(
        incidentDetail = { notFoundResponse() },
        overallSearchArea = { overallSearchArea },
        opSearchAreas = { _, _ -> opSearchAreas },
        searchPaths = { searchPaths },
        mapRevisions = { revisionsResponse(revisions) },
        initialMarkers = { _, _ -> initialMarkers() },
        responseCache = responseCache
    )

    private fun okResponse(body: String): SuriMapApiResponse =
        SuriMapApiResponse(statusCode = 200, body = body, errorCode = null)

    private fun manifestBody(assignedAreaId: String): String =
        """
        {
          "manifestId": "manifest-001",
          "installation": {"policePhoneId": "$POLICE_PHONE_ID", "status": "READY"},
          "assignedAreas": [{"areaId": "$assignedAreaId", "status": "ACTIVE"}],
          "initialMarkers": [
            {"id": "marker-001", "type": "CLUE", "status": "ACTIVE", "location": {"type": "Point", "coordinates": [126.919, 37.519]}}
          ],
          "tiles": []
        }
        """.trimIndent()

    private fun serverRecordingPathLoader(
        status: String = "RECORDING",
        body: String = recordingPathBody(status),
        responseCache: RoomSearchMapResponseCache? = null,
        mapRevisions: suspend (SearchMapSessionContext) -> SuriMapApiResponse = { notFoundResponse() },
        searchPaths: suspend (com.surimap.core.path.SearchPathQuery) -> SuriMapApiResponse = {
            SuriMapApiResponse(statusCode = 200, body = body, errorCode = null)
        }
    ): SearchMapStateLoader = SearchMapStateLoader(
        incidentDetail = { notFoundResponse() },
        overallSearchArea = { notFoundResponse() },
        opSearchAreas = { _, _ -> notFoundResponse() },
        searchPaths = searchPaths,
        mapRevisions = mapRevisions,
        responseCache = responseCache,
        recordingStateStore =
        RoomSearchRecordingStateStore(
            database = database,
            nowMillis = { UPDATED_AT_MS }
        )
    )

    private fun sessionContext(): SearchMapSessionContext = SearchMapSessionContext(
        incidentId = INCIDENT_ID,
        currentOpId = OP_ID,
        currentDutyShiftId = null,
        policePhoneId = POLICE_PHONE_ID,
        accountId = ACCOUNT_ID
    )

    private fun activeRecordingState(): SearchRecordingStateEntity = SearchRecordingStateEntity(
        accountId = ACCOUNT_ID,
        incidentId = INCIDENT_ID,
        opId = OP_ID,
        searchPathId = PATH_ID,
        lifecycleStatus = "ACTIVE",
        activeStartedAt = STARTED_AT_MS,
        accumulatedElapsed = 0L,
        updatedAt = 1L
    )

    private fun recordingPathBody(status: String = "RECORDING"): String =
        """
        {
          "paths": [{
            "id": "$PATH_ID",
            "incidentId": "$INCIDENT_ID",
            "opId": "$OP_ID",
            "accountId": "$ACCOUNT_ID",
            "status": "$status",
            "startedAt": "2026-05-18T04:53:12.331Z"
          }]
        }
        """.trimIndent()

    private fun notFoundResponse(): SuriMapApiResponse =
        SuriMapApiResponse(statusCode = 404, body = null, errorCode = null)

    private companion object {
        val INCIDENT_ID = incidentIdFixture("offline-server-recording-001")
        val OP_ID = opIdFixture("offline-server-recording-001")
        val PATH_ID = pathIdFixture("offline-server-recording-001")
        val POLICE_PHONE_ID = policePhoneIdFixture("offline-server-recording-001")
        const val ACCOUNT_ID = "account-offline-server-recording-001"
        const val STARTED_AT_MS = 1_779_079_992_331L
        const val UPDATED_AT_MS = 1_779_080_000_000L
        const val LARGER_THAN_CURSOR_WINDOW = 3 * 1024 * 1024
        const val TEAM_AREAS_BODY =
            """{"areas":[{"id":"area-a","areaLevel":"TEAM","name":"A팀","geometry":{"type":"Polygon","coordinates":[[[126.91,37.51],[126.92,37.51],[126.92,37.52],[126.91,37.52],[126.91,37.51]]]}},{"id":"area-b","areaLevel":"TEAM","name":"B팀","geometry":{"type":"Polygon","coordinates":[[[126.92,37.51],[126.93,37.51],[126.93,37.52],[126.92,37.52],[126.92,37.51]]]}}]}"""
        const val OVERALL_AREA_BODY =
            """{"id":"overall-001","geometry":{"type":"Polygon","coordinates":[[[126.91,37.51],[126.92,37.51],[126.92,37.52],[126.91,37.52],[126.91,37.51]]]}}"""
    }
}
