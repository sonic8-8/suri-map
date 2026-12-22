package com.surimap.core.offline

import androidx.room.Room
import com.surimap.core.database.SuriMapDatabase
import com.surimap.core.map.OfflineTileCache
import com.surimap.core.network.SuriMapApiClient
import com.surimap.testing.StubCallFactory
import com.surimap.testing.fakeAccessToken
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

// 다 받아 둔 버전이 업무폰의 설치 상태에 어떻게 남는지 확인한다.
@RunWith(RobolectricTestRunner::class)
class OfflinePackageReadyVersionTest {
    private lateinit var database: SuriMapDatabase
    private lateinit var tileCacheDir: File
    private lateinit var tileCache: OfflineTileCache

    @Before
    fun setUp() {
        tileCacheDir = File(RuntimeEnvironment.getApplication().filesDir, "ready-version-tiles")
        tileCacheDir.deleteRecursively()
        tileCache = OfflineTileCache(tileCacheDir)
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            SuriMapDatabase::class.java
        ).build()
    }

    @After
    fun tearDown() {
        database.close()
        tileCacheDir.deleteRecursively()
    }

    @Test
    fun allTilesDownloadedRecordsReadyVersion() = runBlocking {
        val result = install(manifest(version = 1)) { TILE_BYTES }

        assertEquals(OfflinePackageInstallResult.Installed, result)
        assertEquals(1, installation()?.readyManifestVersion)
    }

    @Test
    fun failedNewVersionKeepsPreviousReadyVersionAndTiles() = runBlocking {
        install(manifest(version = 1)) { TILE_BYTES }

        val result = install(manifest(version = 2)) { throw IOException("network lost") }

        assertEquals(OfflinePackageInstallResult.Retry, result)
        assertEquals(2, installation()?.manifestVersion)
        assertEquals(1, installation()?.readyManifestVersion)
        assertArrayEquals(
            TILE_BYTES,
            tileCache.readTile("https://suri-map.internal/tiles/osm-local/15/27935/12960.pbf".toHttpUrl())
        )
    }

    @Test
    fun retryAfterFailureRecordsNewReadyVersion() = runBlocking {
        install(manifest(version = 1)) { TILE_BYTES }
        install(manifest(version = 2)) { throw IOException("network lost") }

        val result = install(manifest(version = 2)) { TILE_BYTES }

        assertEquals(OfflinePackageInstallResult.Installed, result)
        assertEquals(2, installation()?.readyManifestVersion)
    }

    @Test
    fun partlyDownloadedFirstVersionLeavesNoReadyVersion() = runBlocking {
        var requests = 0
        val result =
            install(manifest(version = 1, tileColumns = listOf(27935, 27936))) {
                requests += 1
                if (requests == 1) TILE_BYTES else throw IOException("network lost")
            }

        assertEquals(OfflinePackageInstallResult.Retry, result)
        assertNull(installation()?.readyManifestVersion)
    }

    @Test
    fun manifestWithoutTilesLeavesNoReadyVersion() = runBlocking {
        val result = install(manifest(version = 1, tileColumns = emptyList())) { TILE_BYTES }

        assertEquals(OfflinePackageInstallResult.Retry, result)
        assertNull(installation()?.readyManifestVersion)
    }

    @Test
    fun missingStyleLeavesNoReadyVersion() = runBlocking {
        val result = install(manifest(version = 1, withStyle = false)) { TILE_BYTES }

        assertEquals(OfflinePackageInstallResult.Retry, result)
        assertNull(installation()?.readyManifestVersion)
    }

    @Test
    fun failedGlyphLeavesNoReadyVersion() = runBlocking {
        val result =
            install(
                manifest(version = 1),
                assetBytes = { item ->
                    if (item.itemType == "GLYPH") throw IOException("network lost") else STYLE_BYTES
                }
            ) { TILE_BYTES }

        assertEquals(OfflinePackageInstallResult.Retry, result)
        assertNull(installation()?.readyManifestVersion)
    }

    // CursorWindow보다 큰 응답은 저장한 뒤 다시 읽을 수 없어 지워진다.
    @Test
    fun unsavedOverallSearchAreaKeepsPreviousReadyVersion() = runBlocking {
        install(manifest(version = 1)) { TILE_BYTES }

        val result = install(manifest(version = 2, areaId = "x".repeat(3 * 1024 * 1024))) { TILE_BYTES }

        assertEquals(OfflinePackageInstallResult.Retry, result)
        assertEquals(1, installation()?.readyManifestVersion)
    }

    @Test
    fun downloadedStyleAndGlyphAreReadFromTileCache() = runBlocking {
        install(manifest(version = 1)) { TILE_BYTES }

        assertArrayEquals(
            STYLE_BYTES,
            tileCache.readTile("https://suri-map.internal/tiles/styles/osm-local.json".toHttpUrl())
        )
        assertArrayEquals(
            GLYPH_BYTES,
            tileCache.readTile("https://suri-map.internal/tiles/fonts/Pretendard%20GOV/0-255.pbf".toHttpUrl())
        )
    }

    @Test
    fun manifestNetworkFailureAndServerErrorAreRetried() = runBlocking {
        assertEquals(
            OfflinePackageInstallResult.Retry,
            install(StubCallFactory { throw IOException("network lost") }) { TILE_BYTES }
        )
        assertEquals(
            OfflinePackageInstallResult.Retry,
            install(StubCallFactory { 503 to "{}" }) { TILE_BYTES }
        )
        // 토큰을 갱신하지 못한 채 요청하면 401이 온다. 통신이 돌아온 뒤 다시 받는다.
        assertEquals(
            OfflinePackageInstallResult.Retry,
            install(StubCallFactory { 401 to "{}" }) { TILE_BYTES }
        )
    }

    @Test
    fun manifestRejectionIsNotRetried() = runBlocking {
        assertEquals(
            OfflinePackageInstallResult.Stopped,
            install(StubCallFactory { 409 to """{"error":"package_manifest_not_ready"}""" }) { TILE_BYTES }
        )
    }

    private suspend fun install(
        manifestBody: String,
        assetBytes: (OfflinePackageDownloadItem) -> ByteArray = ::validAssetBytes,
        fetchBytes: (OfflinePackageDownloadItem) -> ByteArray
    ): OfflinePackageInstallResult =
        install(StubCallFactory { 200 to manifestBody }, assetBytes = assetBytes, fetchBytes = fetchBytes)

    private suspend fun install(
        callFactory: StubCallFactory,
        assetBytes: (OfflinePackageDownloadItem) -> ByteArray = ::validAssetBytes,
        fetchBytes: (OfflinePackageDownloadItem) -> ByteArray
    ): OfflinePackageInstallResult = RoomOfflinePackageWorkerInstaller(
        database = database,
        repository =
        OfflinePackageRepository(
            apiClient = SuriMapApiClient(baseUrl = "https://suri-map.internal", callFactory = callFactory)
        ),
        fetchBytes = { item -> if (item.itemType == "TILE") fetchBytes(item) else assetBytes(item) },
        offlineTileCache = tileCache,
        accessTokenProvider = { fakeAccessToken("account-a", 0L) }
    ).install(OfflinePackageWorkerInstallRequest(incidentId = INCIDENT_ID, policePhoneId = POLICE_PHONE_ID))

    private suspend fun installation() = database.offlinePackageInstallationDao().find(INCIDENT_ID, POLICE_PHONE_ID)

    private fun validAssetBytes(item: OfflinePackageDownloadItem): ByteArray =
        if (item.itemType == "STYLE") STYLE_BYTES else GLYPH_BYTES

    private fun manifest(
        version: Int,
        tileColumns: List<Int> = listOf(27935),
        withStyle: Boolean = true,
        areaId: String = "overall-001"
    ): String {
        val tiles =
            tileColumns.joinToString(",") { x ->
                """{"styleId":"osm-local","z":15,"x":$x,"y":12960,"checksum":"$TILE_HASH","bytes":10}"""
            }
        val style =
            """{"itemKey":"style:osm-local","itemType":"STYLE","url":"/tiles/styles/osm-local.json","checksum":null,"bytes":null}"""
        val glyph =
            """{"itemKey":"glyph:Pretendard GOV:0-255","itemType":"GLYPH","url":"/tiles/fonts/Pretendard%20GOV/0-255.pbf","checksum":"$GLYPH_HASH","bytes":10}"""
        val mapAssets = if (withStyle) "$style,$glyph" else glyph
        return """
            {
              "manifestId": "manifest-$version",
              "manifestVersion": $version,
              "operationalPeriods": [{"opId": "op-active", "status": "ACTIVE"}],
              "overallSearchArea": {
                "areaId": "$areaId",
                "polygon": [[126.97, 35.12], [127.01, 35.12], [127.01, 35.15], [126.97, 35.12]]
              },
              "tileItems": [$tiles],
              "mapAssetItems": [$mapAssets],
              "packageItems": [
                {"itemKey": "incident-meta", "itemType": "INCIDENT_META",
                 "sourceVersion": 1, "sourceHash": "sha256:incident"}
              ]
            }
        """.trimIndent()
    }

    private companion object {
        const val INCIDENT_ID = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaa0001"
        const val POLICE_PHONE_ID = "50000000-0000-0000-0000-000000000001"
        const val TILE_HASH = "sha256:256aa026a53e12257562cb73c6a1e4ce769566957c1823773028e08cf6ddb355"
        val TILE_BYTES = "tile-bytes".encodeToByteArray()
        val STYLE_BYTES = """{"version":8,"sources":{},"layers":[]}""".encodeToByteArray()
        val GLYPH_BYTES = "tile-bytes".encodeToByteArray()
        const val GLYPH_HASH = TILE_HASH
    }
}
