package com.surimap.core.offline

import androidx.room.Room
import com.surimap.core.database.SuriMapDatabase
import com.surimap.core.map.OfflineTileCache
import com.surimap.core.network.AccessTokenProvider
import com.surimap.core.network.SuriMapApiClient
import com.surimap.core.network.SuriMapNetworkException
import com.surimap.feature.search.data.RoomSearchMapResponseCache
import com.surimap.feature.search.data.SearchMapSessionContext
import com.surimap.feature.search.data.SearchMapStateLoader
import com.surimap.feature.search.ui.SearchLayerKind
import com.surimap.feature.search.ui.SearchMapUiState
import com.surimap.feature.search.ui.SearchMapViewportBounds
import com.surimap.testing.fakeAccessToken
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlin.reflect.KClass
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class RoomOfflinePackageWorkerInstallerTest {
    private lateinit var database: SuriMapDatabase
    private lateinit var offlineTileCache: OfflineTileCache
    private lateinit var offlineTileCacheDir: File
    private lateinit var manifestCalls: CapturingCallFactory

    @Before
    fun setUp() {
        offlineTileCacheDir = File(RuntimeEnvironment.getApplication().filesDir, "test-offline-map-tiles")
        offlineTileCacheDir.deleteRecursively()
        offlineTileCache = OfflineTileCache(offlineTileCacheDir)
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            SuriMapDatabase::class.java
        ).build()
    }

    @After
    fun tearDown() {
        database.close()
        offlineTileCacheDir.deleteRecursively()
    }

    @Test
    fun installsManifestItemsIntoRoomWithoutQueuingInstallationReport() = runBlocking {
        val installer =
            roomInstaller(
                manifestBody =
                manifestBody(
                    tileSourceHash = "sha256:256aa026a53e12257562cb73c6a1e4ce769566957c1823773028e08cf6ddb355"
                ),
                tileBytes = "tile-bytes".encodeToByteArray()
            )

        installer.install(
            OfflinePackageWorkerInstallRequest(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                clockOffsetMs = 125L,
                clockSyncedAt = CLOCK_SYNCED_AT.toString()
            )
        )

        val items = database.offlinePackageItemStatusDao().findByManifest(
            incidentId = INCIDENT_ID,
            policePhoneId = POLICE_PHONE_ID,
            manifestId = MANIFEST_ID
        )
        val installation = database.offlinePackageInstallationDao().find(INCIDENT_ID, POLICE_PHONE_ID)

        assertEquals(listOf("incident-meta", "tile-1", "style:osm-local"), items.map { it.itemKey })
        assertTrue(items.all { it.status == "DOWNLOADED" || it.status == "SKIPPED" })
        assertArrayEquals(
            "tile-bytes".encodeToByteArray(),
            offlineTileCache.readTile("https://suri-map.internal/tiles/osm-local/15/27935/12960.pbf".toHttpUrl())
        )
        assertEquals("READY", installation!!.status)
        assertTrue(installation.readyForOfflineUse)
        assertEquals(18, installation.readyManifestVersion)
        assertTrue(database.outboxDao().findByIncidentId(INCIDENT_ID).isEmpty())
        assertEquals(0L, localWriteDraftCount())
    }

    @Test
    fun overallSearchAreaIsRestoredWithoutNetworkAfterInstall() = runBlocking {
        roomInstaller(
            manifestBody =
            manifestBody(
                tileSourceHash = "sha256:256aa026a53e12257562cb73c6a1e4ce769566957c1823773028e08cf6ddb355"
            ),
            tileBytes = "tile-bytes".encodeToByteArray()
        ).install(OfflinePackageWorkerInstallRequest(incidentId = INCIDENT_ID, policePhoneId = POLICE_PHONE_ID))

        val state = offlineSearchMap(ACCOUNT_ID)!!

        assertEquals(
            SearchMapViewportBounds(south = 35.12, west = 126.97, north = 35.15, east = 127.01),
            state.viewportBounds
        )
        val overall = state.layers.single { it.kind == SearchLayerKind.Overall }
        assertEquals("overall-001", overall.overlayId)
        val geometry = JSONObject(overall.geoJson!!)
        assertEquals("Polygon", geometry.getString("type"))
        assertEquals(
            "[[[126.97,35.12],[127.01,35.12],[127.01,35.15],[126.97,35.12]]]",
            geometry.getJSONArray("coordinates").toString()
        )
    }

    @Test
    fun overallSearchAreaIsSavedForAccountThatRequestedManifest() = runBlocking {
        var loggedInAccountId = ACCOUNT_ID
        roomInstaller(
            manifestBody =
            manifestBody(
                tileSourceHash = "sha256:256aa026a53e12257562cb73c6a1e4ce769566957c1823773028e08cf6ddb355"
            ),
            tileBytes = "tile-bytes".encodeToByteArray(),
            accessTokenProvider = { fakeAccessToken(loggedInAccountId, 0L) },
            onFetch = { loggedInAccountId = "account-b" }
        ).install(OfflinePackageWorkerInstallRequest(incidentId = INCIDENT_ID, policePhoneId = POLICE_PHONE_ID))

        assertEquals(fakeAccessToken(ACCOUNT_ID, 0L), manifestCalls.lastRequest!!.bearerToken())
        assertNotNull(offlineSearchMap(ACCOUNT_ID))
        assertNull(offlineSearchMap("account-b"))
    }

    @Test
    fun unavailableTokenServerIsRetried() = runBlocking {
        val result =
            roomInstaller(
                manifestBody = "{}",
                tileBytes = byteArrayOf(),
                accessTokenProvider = { throw SuriMapNetworkException(IOException("token_server_unavailable")) }
            ).install(OfflinePackageWorkerInstallRequest(incidentId = INCIDENT_ID, policePhoneId = POLICE_PHONE_ID))

        assertEquals(OfflinePackageInstallResult.Retry, result)
    }

    @Test
    fun installsTopLevelTileItemsFromBackendManifestShape() = runBlocking {
        val fetched = mutableListOf<OfflinePackageDownloadItem>()
        val installer =
            roomInstaller(
                manifestBody =
                manifestBodyWithTileItems(
                    tileSourceHash = "sha256:256aa026a53e12257562cb73c6a1e4ce769566957c1823773028e08cf6ddb355"
                ),
                tileBytes = "tile-bytes".encodeToByteArray(),
                onFetch = { item -> fetched += item }
            )

        installer.install(
            OfflinePackageWorkerInstallRequest(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID
            )
        )

        val items = database.offlinePackageItemStatusDao().findByManifest(
            incidentId = INCIDENT_ID,
            policePhoneId = POLICE_PHONE_ID,
            manifestId = MANIFEST_ID
        )
        val installation = database.offlinePackageInstallationDao().find(INCIDENT_ID, POLICE_PHONE_ID)

        assertEquals(listOf("incident-meta", "tile:osm-local:15:27935:12960"), items.map { it.itemKey })
        assertEquals("/tiles/osm-local/15/27935/12960.pbf", fetched.single().downloadUrl)
        assertEquals("DOWNLOADED", items.single { it.itemType == "TILE" }.status)
        assertEquals(10L, items.single { it.itemType == "TILE" }.bytesTotal)
        assertArrayEquals(
            "tile-bytes".encodeToByteArray(),
            offlineTileCache.readTile("https://suri-map.internal/tiles/osm-local/15/27935/12960.pbf".toHttpUrl())
        )
        assertEquals("READY", installation!!.status)
        assertEquals(2, installation.totalItems)
        assertEquals(2, installation.completedItems)
    }

    @Test
    fun checksumMismatchPersistsFailedTileAndPartialInstallation() = runBlocking {
        val installer =
            roomInstaller(
                manifestBody = manifestBody(tileSourceHash = "sha256:not-the-real-hash"),
                tileBytes = "tile-bytes".encodeToByteArray()
            )

        installer.install(
            OfflinePackageWorkerInstallRequest(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID
            )
        )

        val tile = database.offlinePackageItemStatusDao()
            .findByManifest(INCIDENT_ID, POLICE_PHONE_ID, MANIFEST_ID)
            .single { it.itemKey == "tile-1" }
        val installation = database.offlinePackageInstallationDao().find(INCIDENT_ID, POLICE_PHONE_ID)

        assertEquals("FAILED", tile.status)
        assertEquals("PARTIAL", installation!!.status)
        assertEquals(1, installation.failedItems)
        assertEquals(3, installation.totalItems)
    }

    @Test
    fun httpByteFetcherAddsBootstrapBearerTokenToTileRequest() = runBlocking {
        val callFactory = CapturingCallFactory(response(200, "tile-bytes"))
        val fetcher =
            OfflinePackageHttpByteFetcher(
                apiBaseUrl = "https://suri-map.internal/api",
                accessTokenProvider = AccessTokenProvider { "bootstrap-token-1" },
                callFactory = callFactory
            )

        fetcher.fetch(
            OfflinePackageDownloadItem(
                itemKey = "tile-1",
                itemType = "TILE",
                sourceVersion = 18,
                sourceHash = "sha256:irrelevant",
                downloadUrl = "/tiles/osm-local/15/27935/12960.pbf"
            )
        )

        assertEquals(
            "https://suri-map.internal/tiles/osm-local/15/27935/12960.pbf",
            callFactory.lastRequest!!.url.toString()
        )
        assertEquals("APP", callFactory.lastRequest!!.header("X-Client-Channel"))
        assertEquals("Bearer bootstrap-token-1", callFactory.lastRequest!!.header("Authorization"))
    }

    @Test
    fun httpByteFetcherCanonicalizesLocalTileUriFromTileItemKey() = runBlocking {
        val callFactory = CapturingCallFactory(response(200, "tile-bytes"))
        val fetcher =
            OfflinePackageHttpByteFetcher(
                apiBaseUrl = "https://suri-map.internal/api",
                callFactory = callFactory
            )

        fetcher.fetch(
            OfflinePackageDownloadItem(
                itemKey = "tile:osm-local:15:27935:12960",
                itemType = "TILE",
                sourceVersion = 18,
                sourceHash = "sha256:irrelevant",
                downloadUrl = "local://tiles/inc-precinct-first-001/15/27935/12960.pbf"
            )
        )

        assertEquals(
            "https://suri-map.internal/tiles/osm-local/15/27935/12960.pbf",
            callFactory.lastRequest!!.url.toString()
        )
    }

    private fun localWriteDraftCount(): Long =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM local_write_draft").use { cursor ->
            cursor.moveToFirst()
            cursor.getLong(0)
        }

    private fun Request.bearerToken(): String? = header("Authorization")?.removePrefix("Bearer ")

    private suspend fun offlineSearchMap(accountId: String): SearchMapUiState? = SearchMapStateLoader(
        incidentDetail = { throw IOException("offline") },
        overallSearchArea = { throw IOException("offline") },
        opSearchAreas = { _, _ -> throw IOException("offline") },
        searchPaths = { throw IOException("offline") },
        initialMarkers = { _, _ -> throw IOException("offline") },
        responseCache = RoomSearchMapResponseCache(database)
    ).cached(
        SearchMapSessionContext(
            incidentId = INCIDENT_ID,
            currentOpId = ACTIVE_OP_ID,
            currentDutyShiftId = null,
            accountId = accountId
        )
    )

    private fun roomInstaller(
        manifestBody: String,
        tileBytes: ByteArray,
        accessTokenProvider: AccessTokenProvider = AccessTokenProvider { fakeAccessToken(ACCOUNT_ID, 0L) },
        onFetch: (OfflinePackageDownloadItem) -> Unit = {}
    ): RoomOfflinePackageWorkerInstaller {
        manifestCalls = CapturingCallFactory(response(200, manifestBody))
        val repository =
            OfflinePackageRepository(
                apiClient =
                SuriMapApiClient(
                    baseUrl = "https://suri-map.internal",
                    callFactory = manifestCalls
                )
            )
        return RoomOfflinePackageWorkerInstaller(
            database = database,
            repository = repository,
            fetchBytes = { item ->
                onFetch(item)
                if (item.itemType == "STYLE") STYLE_BYTES else tileBytes
            },
            offlineTileCache = offlineTileCache,
            accessTokenProvider = accessTokenProvider,
            nowMillis = { 1_000L }
        )
    }

    private fun manifestBody(tileSourceHash: String): String =
        """
        {
          "manifestId": "$MANIFEST_ID",
          "incidentId": "$INCIDENT_ID",
          "manifestVersion": 18,
          "operationalPeriods": [
            {"opId": "op-ended", "incidentId": "$INCIDENT_ID", "sequenceNumber": 1, "status": "ENDED", "version": 2},
            {"opId": "$ACTIVE_OP_ID", "incidentId": "$INCIDENT_ID", "sequenceNumber": 2, "status": "ACTIVE", "version": 1}
          ],
          "overallSearchArea": {
            "areaId": "overall-001",
            "incidentId": "$INCIDENT_ID",
            "areaLevel": "OVERALL",
            "status": "ACTIVE",
            "overallAreaHash": "sha256:overall",
            "polygon": [[126.97, 35.12], [127.01, 35.12], [127.01, 35.15], [126.97, 35.12]]
          },
          "mapAssetItems": [
            {"itemKey": "style:osm-local", "itemType": "STYLE", "url": "/tiles/styles/osm-local.json"}
          ],
          "packageItems": [
            {
              "itemKey": "incident-meta",
              "itemType": "INCIDENT_META",
              "sourceVersion": 7,
              "sourceHash": "sha256:incident",
              "payload": {"title": "광주 북구 산악 실종"}
            },
            {
              "itemKey": "tile-1",
              "itemType": "TILE",
              "sourceVersion": 18,
              "sourceHash": "$tileSourceHash",
              "tile": {
                "url": "/tiles/osm-local/15/27935/12960.pbf",
                "checksum": "$tileSourceHash",
                "bytes": 10
              }
            }
          ]
        }
        """.trimIndent()

    private fun manifestBodyWithTileItems(tileSourceHash: String): String =
        """
        {
          "manifestId": "$MANIFEST_ID",
          "incidentId": "$INCIDENT_ID",
          "manifestVersion": 18,
          "tileItems": [
            {
              "styleId": "osm-local",
              "z": 15,
              "x": 27935,
              "y": 12960,
              "url": "local://tiles/inc-precinct-first-001/15/27935/12960.pbf",
              "checksum": "$tileSourceHash",
              "bytes": 10
            }
          ],
          "packageItems": [
            {
              "itemKey": "incident-meta",
              "itemType": "INCIDENT_META",
              "sourceVersion": 7,
              "sourceHash": "sha256:incident",
              "payload": {"title": "광주 북구 산악 실종"}
            },
            {
              "itemKey": "tile-manifest:tile-manifest-inc-precinct-001",
              "itemType": "TILE",
              "sourceVersion": 18,
              "sourceHash": "sha256:tile-manifest"
            }
          ]
        }
        """.trimIndent()

    private class CapturingCallFactory(private val response: Response) : Call.Factory {
        var lastRequest: Request? = null

        override fun newCall(request: Request): Call {
            lastRequest = request
            return CapturingCall(request, response)
        }
    }

    private class CapturingCall(private val request: Request, private val response: Response) : Call {
        override fun request(): Request = request
        override fun execute(): Response = response.newBuilder().request(request).build()
        override fun enqueue(responseCallback: Callback) = error("async calls are not used")
        override fun cancel() = Unit
        override fun isExecuted(): Boolean = false
        override fun isCanceled(): Boolean = false
        override fun timeout(): Timeout = Timeout.NONE
        override fun <T : Any> tag(type: KClass<T>): T? = null
        override fun <T> tag(type: Class<out T>): T? = null
        override fun <T : Any> tag(type: KClass<T>, computeIfAbsent: () -> T): T = computeIfAbsent()
        override fun <T : Any> tag(type: Class<T>, computeIfAbsent: () -> T): T = computeIfAbsent()
        override fun clone(): Call = CapturingCall(request, response)
    }

    private fun response(code: Int, body: String): Response = Response.Builder()
        .request(Request.Builder().url("https://suri-map.internal/api").build())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("OK")
        .body(body.toResponseBody())
        .build()

    private companion object {
        const val INCIDENT_ID = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaa0001"
        const val POLICE_PHONE_ID = "50000000-0000-0000-0000-000000000001"
        const val MANIFEST_ID = "77777777-0000-4000-8000-000000000701"
        const val ACCOUNT_ID = "account-a"
        const val ACTIVE_OP_ID = "op-active"
        val CLOCK_SYNCED_AT: Instant = Instant.parse("2026-05-11T06:00:00.125Z")
        val STYLE_BYTES = """{"version":8,"sources":{},"layers":[]}""".encodeToByteArray()
    }
}
