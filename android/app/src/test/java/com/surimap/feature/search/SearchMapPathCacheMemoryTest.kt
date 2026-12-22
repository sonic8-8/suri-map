package com.surimap.feature.search

import android.os.Looper
import androidx.room.Room
import androidx.room.withTransaction
import com.surimap.core.database.SearchMapPathCacheEntity
import com.surimap.core.database.SearchMapPathCacheRevisionEntity
import com.surimap.core.database.SuriMapDatabase
import com.surimap.core.network.SuriMapApiResponse
import com.surimap.feature.search.data.RoomSearchMapResponseCache
import com.surimap.feature.search.data.SearchMapSessionContext
import com.surimap.feature.search.data.SearchMapStateLoader
import com.surimap.feature.search.ui.SearchLayerKind
import com.surimap.feature.search.ui.SearchMapUiState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

// 이 테스트는 app/build.gradle.kts의 searchMapPathCacheMemoryTest 작업에서 192MiB 힙으로 실행된다.
@RunWith(RobolectricTestRunner::class)
class SearchMapPathCacheMemoryTest {
    private lateinit var database: SuriMapDatabase

    @Before
    fun setUp() {
        assertTrue(Runtime.getRuntime().maxMemory() <= HEAP_BYTES)
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            SuriMapDatabase::class.java
        ).build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun cachedPathsAreConvertedAgainWhilePreviousMapStateIsDisplayed() = runBlocking {
        seedCache()

        // 화면을 다시 만들면 loader도 새로 만들어지므로 이전 지도 상태를 둔 채 캐시가 다시 변환된다.
        val displayed = loader().cached(CONTEXT)
        val next = loader().cached(CONTEXT)

        assertAllPathsDrawnInOrder(displayed)
        assertAllPathsDrawnInOrder(next)
    }

    @Test
    fun newRevisionFromServerIsCachedAndConvertedWhilePreviousMapStateIsDisplayed() = runBlocking {
        seedCache()
        val loader =
            loader(remoteRevision = "revision-2") {
                SuriMapApiResponse(200, serverBody(), null)
            }
        val displayed = loader.cached(CONTEXT)

        val next = loader.load(CONTEXT)

        assertAllPathsDrawnInOrder(displayed)
        assertAllPathsDrawnInOrder(next)
        assertEquals("revision-2", RoomSearchMapResponseCache(database).revisions(CONTEXT)["search_paths"])
    }

    @Test
    fun mapStateIsConvertedOffMainThreadAndOverallAreaIsHandedOverOnMainThread() = runBlocking {
        assertEquals(Looper.getMainLooper(), Looper.myLooper())
        seedCache()
        val loader =
            loader(remoteRevision = "revision-2") {
                SuriMapApiResponse(200, serverBody(), null)
            }
        var overallLooper: Looper? = null
        val before = currentThreadAllocatedBytes()

        loader.cached(CONTEXT)
        loader.load(CONTEXT) { overallLooper = Looper.myLooper() }

        val allocated = currentThreadAllocatedBytes() - before
        assertTrue("메인 스레드의 누적 할당량: $allocated", allocated < TOTAL_BYTES / 10)
        assertEquals(Looper.getMainLooper(), overallLooper)
    }

    private fun loader(remoteRevision: String = "revision-1", searchPaths: () -> SuriMapApiResponse = { UNAVAILABLE }) =
        SearchMapStateLoader(
            responseCache = RoomSearchMapResponseCache(database),
            incidentDetail = { UNAVAILABLE },
            overallSearchArea = { UNAVAILABLE },
            opSearchAreas = { _, _ -> UNAVAILABLE },
            mapRevisions = {
                SuriMapApiResponse(
                    200,
                    """{"sources":[{"source":"search_paths","revision":"$remoteRevision"}]}""",
                    null
                )
            },
            searchPaths = { searchPaths() }
        )

    private fun assertAllPathsDrawnInOrder(state: SearchMapUiState?) {
        assertEquals(
            List(ROW_COUNT, ::pathId),
            state?.layers?.filter { it.kind == SearchLayerKind.Path }?.map { it.overlayId }
        )
    }

    private suspend fun seedCache() {
        val dao = database.searchMapPathCacheDao()
        var bytes = 0
        database.withTransaction {
            repeat(ROW_COUNT) { index ->
                val body = pathBody(index)
                bytes += body.length
                dao.upsert(SearchMapPathCacheEntity("incident", "op", pathId(index), index, "hash-$index", body))
            }
            dao.upsertRevision(SearchMapPathCacheRevisionEntity("incident", "op", "revision-1"))
        }
        assertEquals(TOTAL_BYTES, bytes)
    }

    private fun serverBody(): String = buildString(TOTAL_BYTES + ROW_COUNT + 11) {
        append("""{"paths":[""")
        repeat(ROW_COUNT) { index ->
            if (index > 0) append(',')
            append(pathBody(index))
        }
        append("]}")
    }

    private fun pathId(index: Int): String = "path-${index.toString().padStart(4, '0')}"

    // 앱이 종료된 에뮬레이터의 캐시와 행 수, 본문 합계, 가장 큰 행의 크기를 맞췄다. 본문은 모두 ASCII다.
    private fun pathBody(index: Int): String {
        val remainingBytes = TOTAL_BYTES - MAX_ROW_BYTES
        val size =
            if (index == 0) {
                MAX_ROW_BYTES
            } else {
                remainingBytes / (ROW_COUNT - 1) + if (index <= remainingBytes % (ROW_COUNT - 1)) 1 else 0
            }
        val prefix =
            """{"id":"${pathId(index)}","accountId":"other-account","status":"ENDED","geometry":""" +
                """{"type":"LineString","coordinates":["""
        val coordinate = "[126.988800,35.134000],"
        val lastCoordinate = """[126.988800,35.134000]]},"padding":""""
        val end = "\"}"
        val coordinateBytes = size - prefix.length - lastCoordinate.length - end.length
        return prefix + coordinate.repeat(coordinateBytes / coordinate.length) + lastCoordinate +
            "x".repeat(coordinateBytes % coordinate.length) + end
    }

    // Android API에 없는 JVM 측정 함수라서 리플렉션으로 부른다.
    private fun currentThreadAllocatedBytes(): Long {
        val bean = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
        return Class.forName("com.sun.management.ThreadMXBean")
            .getMethod("getCurrentThreadAllocatedBytes")
            .invoke(bean) as Long
    }

    private companion object {
        const val HEAP_BYTES = 192L * 1024 * 1024
        const val ROW_COUNT = 482
        const val TOTAL_BYTES = 15_875_000
        const val MAX_ROW_BYTES = 69_865
        val UNAVAILABLE = SuriMapApiResponse(503, null, null)
        val CONTEXT = SearchMapSessionContext("incident", "op", null, accountId = "account")
    }
}
