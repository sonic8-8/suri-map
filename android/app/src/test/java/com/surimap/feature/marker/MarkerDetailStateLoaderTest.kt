package com.surimap.feature.marker

import androidx.room.Room
import com.surimap.core.database.SuriMapDatabase
import com.surimap.core.marker.MarkerReadQuery
import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.sync.RoomSyncClient
import com.surimap.feature.marker.data.MarkerDetailSessionContext
import com.surimap.feature.marker.data.MarkerDetailStateLoader
import com.surimap.feature.marker.data.MarkerLocalRecorder
import com.surimap.feature.marker.data.MarkerLocation
import com.surimap.feature.marker.data.MarkerUpsertInput
import com.surimap.feature.marker.data.MarkerWriteContext
import com.surimap.feature.marker.data.MarkerWriteResult
import com.surimap.feature.marker.ui.MarkerDetailPhotoStatus
import com.surimap.feature.marker.ui.MarkerType
import com.surimap.feature.search.data.RoomSearchMapResponseCache
import com.surimap.feature.search.data.SearchMapSessionContext
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.markerIdFixture
import com.surimap.testing.opIdFixture
import com.surimap.testing.photoIdFixture
import com.surimap.testing.policePhoneIdFixture
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class MarkerDetailStateLoaderTest {
    private lateinit var database: SuriMapDatabase
    private lateinit var responseCache: RoomSearchMapResponseCache

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            SuriMapDatabase::class.java
        ).build()
        responseCache = RoomSearchMapResponseCache(database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun markerQueryResultMapsVersionLocationPermissionAndPhotoSummary() = runBlocking {
        var capturedQuery: MarkerReadQuery? = null
        val loader =
            MarkerDetailStateLoader { query ->
                capturedQuery = query
                SuriMapApiResponse(
                    statusCode = 200,
                    body =
                    """
                    {
                      "incidentId": "$INCIDENT_ID",
                      "markers": [
                        {
                          "id": "$MARKER_ID",
                          "incidentId": "$INCIDENT_ID",
                          "opId": "$OP_ID",
                          "accountId": "$LOGGED_IN_ACCOUNT_ID",
                          "type": "CLUE",
                          "status": "ACTIVE",
                          "version": 7,
                          "location": {"type": "Point", "coordinates": [126.970123, 37.580123]},
                          "memo": "검정 패딩 발견",
                          "occurredAt": "2026-05-14T02:30:00Z",
                          "photoSummary": [
                            {
                              "photoId": "$PHOTO_ID",
                              "status": "ATTACHED",
                              "version": 2,
                              "contentType": "image/jpeg",
                              "sizeBytes": 2789070,
                              "attachedAt": "2026-05-14T02:32:00Z",
                              "photoUrl": "https://photo.example/full.jpg",
                              "thumbnailUrl": "https://photo.example/thumb.jpg"
                            }
                          ]
                        }
                      ]
                    }
                    """.trimIndent(),
                    errorCode = null
                )
            }

        val state = loader.load(CONTEXT)

        assertEquals(MarkerReadQuery(incidentId = INCIDENT_ID, opId = OP_ID), capturedQuery)
        assertEquals(MARKER_ID, state.markerId)
        assertEquals(MarkerType.CLUE, state.markerType)
        assertEquals(7L, state.version)
        assertEquals(126.970123, state.lon!!, 0.000001)
        assertEquals(37.580123, state.lat!!, 0.000001)
        assertTrue(state.canEdit)
        assertTrue(state.canSave)
        assertTrue(state.canDelete)
        assertEquals("수정 이력 7회", state.versionLabel)
        assertEquals("동기화", state.syncLabel)
        assertEquals("현장 요원", state.accountLabel)
        assertEquals("37.580123, 126.970123", state.locationLabel)
        assertEquals(1, state.photos.size)
        assertEquals(MarkerDetailPhotoStatus.Attached, state.photos.single().status)
        assertEquals("image/jpeg", state.photos.single().contentType)
        assertEquals(2789070L, state.photos.single().sizeBytes)
        assertEquals("2026-05-14T02:32:00Z", state.photos.single().attachedAtLabel)
        assertEquals("https://photo.example/full.jpg", state.photos.single().photoUrl)
        assertEquals("https://photo.example/thumb.jpg", state.photos.single().thumbnailUrl)
        assertEquals("https://photo.example/thumb.jpg", state.photos.single().previewUrl)
        assertEquals("https://photo.example/full.jpg", state.photos.single().viewUrl)
        assertTrue(state.visibleText().contains("사진 열기"))
        assertFalse(state.visibleText().contains("CLUE"))
        assertFalse(state.visibleText().any { it.contains(LOGGED_IN_ACCOUNT_ID) })
    }

    @Test
    fun markerCreatedByDifferentAccountIsReadonlyOnSamePolicePhone() = runBlocking {
        val loader =
            MarkerDetailStateLoader {
                SuriMapApiResponse(
                    statusCode = 200,
                    body =
                    """
                    {
                      "markers": [
                        {
                          "id": "$MARKER_ID",
                          "accountId": "acct-other",
                          "type": "PERSON_FOUND",
                          "status": "ACTIVE",
                          "version": 3,
                          "geometry": {"type": "Point", "coordinates": [126.95, 35.162]},
                          "memo": "같은 폴리폰에서 다른 계정이 작성"
                        }
                      ]
                    }
                    """.trimIndent(),
                    errorCode = null
                )
            }

        val state = loader.load(CONTEXT)

        assertFalse(state.canEdit)
        assertFalse(state.canSave)
        assertFalse(state.canDelete)
        assertTrue(state.visibleText().any { it.contains("읽기 전용") })
    }

    @Test
    fun ownMarkerIsReadonlyWhenNotOnDuty() = runBlocking {
        val loader =
            MarkerDetailStateLoader {
                SuriMapApiResponse(
                    statusCode = 200,
                    body =
                    """
                    {
                      "markers": [
                        {
                          "id": "$MARKER_ID",
                          "accountId": "$LOGGED_IN_ACCOUNT_ID",
                          "type": "CLUE",
                          "status": "ACTIVE",
                          "version": 1,
                          "geometry": {"type": "Point", "coordinates": [126.95, 35.162]},
                          "memo": "근무 종료 전 기록"
                        }
                      ]
                    }
                    """.trimIndent(),
                    errorCode = null
                )
            }

        val state = loader.load(CONTEXT.copy(onDuty = false))

        assertEquals("근무 종료 전 기록", state.memo)
        assertFalse(state.canEdit)
        assertFalse(state.canSave)
        assertFalse(state.canDelete)
    }

    @Test
    fun uuidAccountIdIsHiddenFromMarkerDetailLabel() = runBlocking {
        val loader =
            MarkerDetailStateLoader {
                SuriMapApiResponse(
                    statusCode = 200,
                    body =
                    """
                    {
                      "markers": [
                        {
                          "id": "$MARKER_ID",
                          "accountId": "d1000000-0000-4000-8000-000000000003",
                          "type": "CLUE",
                          "status": "ACTIVE",
                          "version": 1,
                          "geometry": {"type": "Point", "coordinates": [126.95, 35.162]},
                          "memo": "UUID 작성자 숨김 확인"
                        }
                      ]
                    }
                    """.trimIndent(),
                    errorCode = null
                )
            }

        val state = loader.load(CONTEXT)

        assertEquals("현장 요원", state.accountLabel)
        assertFalse(state.visibleText().any { it.contains("d1000000-0000-4000-8000-000000000003") })
    }

    @Test
    fun missingMarkerOrReadFailureReturnsUnavailableState() = runBlocking {
        val missingLoader =
            MarkerDetailStateLoader {
                SuriMapApiResponse(statusCode = 200, body = """{"markers":[]}""", errorCode = null)
            }
        val failureLoader =
            MarkerDetailStateLoader {
                SuriMapApiResponse(statusCode = 500, body = """{"error":"server_error"}""", errorCode = "server_error")
            }

        val missing = missingLoader.load(CONTEXT)
        val failure = failureLoader.load(CONTEXT)
        val invalid = missingLoader.load(CONTEXT.copy(incidentId = null))

        assertEquals("조회 실패", missing.syncLabel)
        assertEquals("조회 실패", failure.syncLabel)
        assertEquals("조회 실패", invalid.syncLabel)
        assertFalse(missing.canEdit)
        assertFalse(failure.canSave)
        assertFalse(invalid.canDelete)
    }

    @Test
    fun savedServerResponseIsShownWhenNextServerReadFails() = runBlocking {
        val online = loader { response(200, markersBody(version = 7, memo = "검정 패딩 발견")) }
        val offline = loader { throw IOException("offline") }

        online.load(CONTEXT)
        val state = offline.load(CONTEXT)

        assertEquals("검정 패딩 발견", state.memo)
        assertEquals(7L, state.version)
        assertTrue(state.canEdit)
        assertEquals(state, offline.cached(CONTEXT))
    }

    @Test
    fun savedMarkerIsShownWhenServerReturnsError() = runBlocking {
        loader { response(200, markersBody(version = 7, memo = "검정 패딩 발견")) }.load(CONTEXT)

        val state = loader { response(500, """{"error":"server_error"}""") }.load(CONTEXT)

        assertEquals("검정 패딩 발견", state.memo)
    }

    @Test
    fun markerMissingFromLatestServerResponseIsUnavailable() = runBlocking {
        loader { response(200, markersBody(version = 7, memo = "검정 패딩 발견")) }.load(CONTEXT)

        val state = loader { response(200, """{"markers":[]}""") }.load(CONTEXT)

        assertEquals("조회 실패", state.syncLabel)
    }

    @Test
    fun offlinePackageMarkerIsShownBeforeFirstLiveMarkerResponse() = runBlocking {
        responseCache.upsertIfChanged(
            context = MAP_CONTEXT,
            source = "initial_markers",
            body = markersBody(version = 2, memo = "패키지 마커").replace("\"markers\"", "\"initialMarkers\"")
        )

        val state = loader { throw IOException("offline") }.load(CONTEXT)

        assertEquals("패키지 마커", state.memo)
    }

    @Test
    fun searchMapRevisionIsKeptWhenDetailSavesServerResponse() = runBlocking {
        responseCache.upsertIfChanged(MAP_CONTEXT, "live_markers", """{"markers":[]}""", "revision-1")

        loader { response(200, markersBody(version = 7, memo = "검정 패딩 발견")) }.load(CONTEXT)

        assertEquals("revision-1", responseCache.revisions(MAP_CONTEXT)["live_markers"])
    }

    @Test
    fun unsentMarkerIsShownOnlyToAccountThatWroteIt() = runBlocking {
        createLocalMarker(memo = "전송 전 단서")
        val offline = loader { throw IOException("offline") }

        val own = offline.load(CONTEXT)
        val other = offline.load(CONTEXT.copy(accountId = "acct-other"))

        assertEquals("전송 전 단서", own.memo)
        assertEquals("전송 대기", own.syncLabel)
        assertEquals("35.163100, 126.913400", own.locationLabel)
        assertFalse(own.canEdit)
        assertEquals("조회 실패", other.syncLabel)
    }

    @Test
    fun ackedMarkerIsShownOfflineBeforeMapCacheReceivesIt() = runBlocking {
        responseCache.upsertIfChanged(MAP_CONTEXT, "live_markers", """{"markers":[]}""", "revision-1")
        val outboxId = createLocalMarker(memo = "전송을 마친 단서")
        val outboxDao = database.outboxDao()
        val offline = loader { throw IOException("offline") }

        listOf("ACKED", "PURGED").forEach { status ->
            outboxDao.upsert(
                outboxDao.findById(outboxId)!!.copy(idempotencyStatus = status, localMirrorStatus = "SYNCED")
            )

            assertEquals(status, "전송을 마친 단서", offline.load(CONTEXT).memo)
            assertEquals(status, "조회 실패", offline.load(CONTEXT.copy(accountId = "acct-other")).syncLabel)
        }
        val missingOnServer = loader { response(200, """{"markers":[]}""") }.load(CONTEXT)
        assertEquals("조회 실패", missingOnServer.syncLabel)
    }

    private suspend fun createLocalMarker(memo: String): String {
        val recorder =
            MarkerLocalRecorder(
                syncClient = RoomSyncClient(database),
                localMarkerDao = database.localMarkerDao()
            )
        val result =
            recorder.createMarker(
                context =
                MarkerWriteContext(
                    incidentId = INCIDENT_ID,
                    opId = OP_ID,
                    policePhoneId = CONTEXT.policePhoneId,
                    accountId = LOGGED_IN_ACCOUNT_ID
                ),
                input =
                MarkerUpsertInput(
                    markerId = MARKER_ID,
                    type = "CLUE",
                    location = MarkerLocation(lon = 126.9134, lat = 35.1631),
                    memo = memo
                )
            )
        return (result as MarkerWriteResult.Enqueued).outboxId
    }

    private fun loader(markerRead: suspend (MarkerReadQuery) -> SuriMapApiResponse): MarkerDetailStateLoader =
        MarkerDetailStateLoader(
            responseCache = responseCache,
            localMarkerDao = database.localMarkerDao(),
            markerRead = markerRead
        )

    private fun response(statusCode: Int, body: String): SuriMapApiResponse = SuriMapApiResponse(
        statusCode = statusCode,
        body = body,
        errorCode = null
    )

    private fun markersBody(version: Long, memo: String): String = """
        {
          "markers": [
            {
              "id": "$MARKER_ID",
              "accountId": "$LOGGED_IN_ACCOUNT_ID",
              "type": "CLUE",
              "status": "ACTIVE",
              "version": $version,
              "location": {"type": "Point", "coordinates": [126.970123, 37.580123]},
              "memo": "$memo"
            }
          ]
        }
    """.trimIndent()

    private companion object {
        val INCIDENT_ID = incidentIdFixture("precinct-first-001")
        val OP_ID = opIdFixture("003")
        const val LOGGED_IN_ACCOUNT_ID = "acct-field-alpha"
        val MARKER_ID = markerIdFixture("detail-001")
        val PHOTO_ID = photoIdFixture("photo-001")
        val CONTEXT =
            MarkerDetailSessionContext(
                incidentId = INCIDENT_ID,
                opId = OP_ID,
                policePhoneId = policePhoneIdFixture("precinct-001"),
                accountId = LOGGED_IN_ACCOUNT_ID,
                markerId = MARKER_ID,
                onDuty = true
            )
        val MAP_CONTEXT =
            SearchMapSessionContext(
                incidentId = INCIDENT_ID,
                currentOpId = OP_ID,
                currentDutyShiftId = null,
                accountId = LOGGED_IN_ACCOUNT_ID
            )
    }
}
