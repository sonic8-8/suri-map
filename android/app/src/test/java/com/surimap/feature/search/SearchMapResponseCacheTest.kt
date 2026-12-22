package com.surimap.feature.search

import androidx.room.Room
import com.surimap.core.database.SearchMapPathCacheEntity
import com.surimap.core.database.SearchMapPathCacheRevisionEntity
import com.surimap.core.database.SearchMapResponseCacheEntity
import com.surimap.core.database.SuriMapDatabase
import com.surimap.feature.search.data.RoomSearchMapResponseCache
import com.surimap.feature.search.data.SearchMapSessionContext
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.opIdFixture
import com.surimap.testing.policePhoneIdFixture
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SearchMapResponseCacheTest {
    private lateinit var database: SuriMapDatabase
    private lateinit var cache: RoomSearchMapResponseCache
    private var now = 1_000L

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            SuriMapDatabase::class.java
        ).build()
        cache = RoomSearchMapResponseCache(database = database, nowMillis = { now })
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun roomSearchMapResponseCacheSkipsUnchangedBodyWritesAndUpdatesChangedBodies() = runBlocking {
        cache.upsertIfChanged(CONTEXT, source = "live_markers", body = """{"markers":[]}""", sourceRevision = "rev-1")
        now = 2_000L
        cache.upsertIfChanged(CONTEXT, source = "live_markers", body = """{"markers":[]}""", sourceRevision = "rev-1")

        assertEquals(1_000L, findRow("live_markers")!!.updatedAt)
        assertEquals("""{"markers":[]}""", cache.read(CONTEXT, "live_markers"))
        assertEquals("rev-1", cache.revisions(CONTEXT)["live_markers"])

        now = 3_000L
        cache.upsertIfChanged(
            CONTEXT,
            source = "live_markers",
            body = """{"markers":[{"id":"m1"}]}""",
            sourceRevision = "rev-2"
        )

        assertEquals(3_000L, findRow("live_markers")!!.updatedAt)
        assertEquals("rev-2", cache.revisions(CONTEXT)["live_markers"])
        assertEquals("""{"markers":[{"id":"m1"}]}""", cache.read(CONTEXT, "live_markers"))
    }

    @Test
    fun searchPathsAreStoredOneRowPerPathInServerOrder() = runBlocking {
        cache.upsertIfChanged(
            CONTEXT,
            source = "search_paths",
            body = """{"paths":[{"id":"p2","status":"ENDED"},{"id":"p1","status":"RECORDING"}]}""",
            sourceRevision = "paths-rev-1"
        )

        assertEquals(listOf("p2", "p1"), storedPathIds())
        assertEquals(listOf("p2" to "ENDED", "p1" to "RECORDING"), cachedPaths())
        assertEquals("paths-rev-1", cache.revisions(CONTEXT)["search_paths"])

        cache.upsertIfChanged(
            CONTEXT,
            source = "search_paths",
            body = """{"paths":[{"id":"p1","status":"ENDED"},{"id":"p3","status":"RECORDING"}]}""",
            sourceRevision = "paths-rev-2"
        )

        assertEquals(listOf("p1", "p3"), storedPathIds())
        assertEquals(listOf("p1" to "ENDED", "p3" to "RECORDING"), cachedPaths())
        assertEquals("paths-rev-2", cache.revisions(CONTEXT)["search_paths"])
        assertNull(findRow("search_paths"))
    }

    @Test
    fun emptySearchPathResponseIsCached() = runBlocking {
        cache.upsertIfChanged(
            CONTEXT,
            source = "search_paths",
            body = """{"paths":[]}""",
            sourceRevision = "paths-rev-1"
        )

        assertEquals(emptyList<String>(), readPathBodies())
        assertEquals("paths-rev-1", cache.revisions(CONTEXT)["search_paths"])
    }

    @Test
    fun searchPathListIsFoundAmongOtherResponseFields() = runBlocking {
        cache.upsertIfChanged(
            CONTEXT,
            source = "search_paths",
            body = """ { "meta" : {"paths":[1,"]}"]}, "paths" : [ {"id":"p1","status":"a,]}\"b"} ] , "total" : 1 } """,
            sourceRevision = "paths-rev-1"
        )

        assertEquals(listOf("p1" to "a,]}\"b"), cachedPaths())
    }

    @Test
    fun searchPathResponseWithoutDistinctPathIdsIsNotCached() = runBlocking {
        listOf(
            """{"paths":[null]}""",
            """{"paths":[{"status":"ENDED"}]}""",
            """{"paths":[{"id":"p1"},{"id":"p2"}""",
            """{"paths":[{"id":"p1"},{"id":"p1"}]}"""
        ).forEach { body ->
            cache.upsertIfChanged(CONTEXT, source = "search_paths", body = body, sourceRevision = "paths-rev-1")

            assertNull(readPathBodies())
            assertNull(cache.revisions(CONTEXT)["search_paths"])
        }
    }

    @Test
    fun searchPathsLargerThanCursorWindowInTotalAreReadBack() = runBlocking {
        val padding = "x".repeat(CURSOR_WINDOW_BYTES / 4)
        val body = (1..8).joinToString(",", """{"paths":[""", "]}") { index ->
            """{"id":"p$index","status":"$padding"}"""
        }

        cache.upsertIfChanged(CONTEXT, source = "search_paths", body = body, sourceRevision = "paths-rev-1")

        assertEquals((1..8).map { index -> "p$index" to padding }, cachedPaths())
    }

    @Test
    fun sameAccountUsesSameCacheOnAnotherPolicePhone() = runBlocking {
        cache.upsertIfChanged(CONTEXT, source = "live_markers", body = """{"markers":[]}""", sourceRevision = "rev-1")
        cache.upsertIfChanged(
            CONTEXT,
            source = "search_paths",
            body = """{"paths":[]}""",
            sourceRevision = "paths-rev-1"
        )

        val otherPhone = CONTEXT.copy(policePhoneId = policePhoneIdFixture("precinct-002"))

        assertEquals("""{"markers":[]}""", cache.read(otherPhone, "live_markers"))
        assertEquals(
            mapOf("live_markers" to "rev-1", "search_paths" to "paths-rev-1"),
            cache.revisions(otherPhone)
        )
    }

    @Test
    fun anotherAccountSharesOnlySearchPaths() = runBlocking {
        cache.upsertIfChanged(
            CONTEXT,
            source = "initial_markers",
            body = """{"assignedAreas":[]}""",
            sourceRevision = "rev-1"
        )
        cache.upsertIfChanged(
            CONTEXT,
            source = "search_paths",
            body = """{"paths":[]}""",
            sourceRevision = "paths-rev-1"
        )

        val otherAccount = CONTEXT.copy(accountId = "account-b")

        assertNull(cache.read(otherAccount, "initial_markers"))
        assertEquals(emptyList<String>(), readPathBodies(otherAccount))
        assertEquals(mapOf("search_paths" to "paths-rev-1"), cache.revisions(otherAccount))
    }

    @Test
    fun responseLargerThanCursorWindowIsNotCached() = runBlocking {
        cache.upsertIfChanged(CONTEXT, source = "live_markers", body = oversizedBody(), sourceRevision = "rev-1")

        assertEquals(emptyMap<String, String>(), cache.revisions(CONTEXT))
        assertNull(cache.read(CONTEXT, "live_markers"))
    }

    @Test
    fun readDeletesOversizedRow() = runBlocking {
        insertOversizedRow()

        assertNull(cache.read(CONTEXT, "live_markers"))

        assertEquals(emptyMap<String, String>(), cache.revisions(CONTEXT))
    }

    @Test
    fun revisionsAreReadWithoutBodyOfOversizedRow() = runBlocking {
        insertOversizedRow()

        assertEquals(mapOf("live_markers" to "oversized-rev"), cache.revisions(CONTEXT))
    }

    @Test
    fun upsertReplacesOversizedRow() = runBlocking {
        insertOversizedRow()

        cache.upsertIfChanged(CONTEXT, source = "live_markers", body = """{"markers":[]}""", sourceRevision = "rev-2")

        assertEquals("""{"markers":[]}""", cache.read(CONTEXT, "live_markers"))
        assertEquals("rev-2", cache.revisions(CONTEXT)["live_markers"])
    }

    @Test
    fun oversizedPathRowIsDeletedAndSearchPathsAreTreatedAsNotCached() = runBlocking {
        val pathDao = database.searchMapPathCacheDao()
        pathDao.upsert(pathRow(pathId = "p1", position = 0, body = """{"id":"p1"}"""))
        pathDao.upsert(pathRow(pathId = "p2", position = 1, body = oversizedBody()))
        pathDao.upsertRevision(SearchMapPathCacheRevisionEntity(INCIDENT_ID, OP_ID, "paths-rev-1"))

        assertNull(readPathBodies())

        assertEquals(listOf("p1"), storedPathIds())
        assertNull(cache.revisions(CONTEXT)["search_paths"])
        assertNull(readPathBodies())
    }

    private suspend fun findRow(source: String): SearchMapResponseCacheEntity? =
        database.searchMapResponseCacheDao().find(
            incidentId = INCIDENT_ID,
            opId = OP_ID,
            accountId = ACCOUNT_ID,
            source = source
        )

    private suspend fun storedPathIds(): List<String> =
        database.searchMapPathCacheDao().findVersions(INCIDENT_ID, OP_ID).map { version -> version.pathId }

    private suspend fun cachedPaths(): List<Pair<String, String>> =
        readPathBodies()!!.map(::JSONObject).map { path -> path.getString("id") to path.getString("status") }

    private suspend fun readPathBodies(context: SearchMapSessionContext = CONTEXT): List<String>? {
        val bodies = mutableListOf<String>()
        return if (cache.readPaths(context) { body -> bodies += body }) bodies else null
    }

    private suspend fun insertOversizedRow() {
        database.searchMapResponseCacheDao().upsert(
            SearchMapResponseCacheEntity(
                incidentId = INCIDENT_ID,
                opId = OP_ID,
                accountId = ACCOUNT_ID,
                source = "live_markers",
                bodyHash = "sha256:oversized",
                sourceRevision = "oversized-rev",
                bodyJson = oversizedBody(),
                updatedAt = 1L
            )
        )
    }

    private fun pathRow(pathId: String, position: Int, body: String) = SearchMapPathCacheEntity(
        incidentId = INCIDENT_ID,
        opId = OP_ID,
        pathId = pathId,
        position = position,
        bodyHash = "sha256:$pathId",
        bodyJson = body
    )

    private fun oversizedBody(): String = """{"padding":"${"x".repeat(CURSOR_WINDOW_BYTES)}"}"""

    private companion object {
        // AOSP 기본 CursorWindow 크기인 2MB다.
        const val CURSOR_WINDOW_BYTES = 2 * 1024 * 1024
        const val ACCOUNT_ID = "account-a"
        val INCIDENT_ID = incidentIdFixture("precinct-first-001")
        val OP_ID = opIdFixture("precinct-first-001")
        val POLICE_PHONE_ID = policePhoneIdFixture("precinct-001")
        val CONTEXT =
            SearchMapSessionContext(
                incidentId = INCIDENT_ID,
                currentOpId = OP_ID,
                currentDutyShiftId = null,
                policePhoneId = POLICE_PHONE_ID,
                accountId = ACCOUNT_ID
            )
    }
}
