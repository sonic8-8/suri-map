package com.surimap.core.offline

import com.surimap.testing.incidentIdFixture
import com.surimap.testing.manifestIdFixture
import com.surimap.testing.policePhoneIdFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OfflinePackageDownloadPlanTest {

    @Test
    fun manifestPackageItemsMapToDownloadPlanAndInitialStatuses() {
        val plan =
            OfflinePackageDownloadPlan.fromManifestJson(
                """
                {
                  "manifestId": "$MANIFEST_ID",
                  "incidentId": "$INCIDENT_ID",
                  "manifestVersion": 18,
                  "packageItems": [
                    {
                      "itemKey": "incident-meta",
                      "itemType": "INCIDENT_META",
                      "sourceVersion": 7,
                      "sourceHash": "sha256:incident",
                      "payload": {"title": "광주 북구 산악 실종"}
                    },
                    {
                      "itemKey": "tile:osm-local:15:27935:12960",
                      "itemType": "TILE",
                      "sourceVersion": 18,
                      "sourceHash": "sha256:tile",
                      "tile": {
                        "url": "/tiles/osm-local/15/27935/12960.pbf",
                        "checksum": "sha256:tile",
                        "bytes": 4096
                      }
                    }
                  ]
                }
                """.trimIndent()
            )

        assertEquals(MANIFEST_ID, plan!!.manifestId)
        assertEquals(18, plan.manifestVersion)
        assertEquals(listOf("incident-meta", "tile:osm-local:15:27935:12960"), plan.items.map { it.itemKey })
        assertNull(plan.items.first().downloadUrl)
        assertEquals("/tiles/osm-local/15/27935/12960.pbf", plan.items.last().downloadUrl)
        assertEquals(4096L, plan.items.last().bytesTotal)

        val statuses = plan.initialItemStatuses(INCIDENT_ID, POLICE_PHONE_ID)

        assertEquals("PENDING", statuses.single { it.itemKey == "incident-meta" }.status)
        assertNull(statuses.single { it.itemKey == "incident-meta" }.bytesTotal)
        assertEquals("PENDING", statuses.single { it.itemType == "TILE" }.status)
        assertEquals(4096L, statuses.single { it.itemType == "TILE" }.bytesTotal)
        assertNull(statuses.single { it.itemType == "TILE" }.bytesDownloaded)
    }

    @Test
    fun manifestTileItemsMapToConcreteTileDownloads() {
        val plan =
            OfflinePackageDownloadPlan.fromManifestJson(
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
                      "checksum": "sha256:tile-a",
                      "bytes": 18432
                    }
                  ],
                  "packageItems": [
                    {
                      "itemKey": "incident-meta",
                      "itemType": "INCIDENT_META",
                      "sourceVersion": 7,
                      "sourceHash": "sha256:incident"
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
            )

        assertEquals(
            listOf("incident-meta", "tile:osm-local:15:27935:12960"),
            plan!!.items.map { it.itemKey }
        )
        val tile = plan.items.single { it.itemType == "TILE" }
        assertEquals("/tiles/osm-local/15/27935/12960.pbf", tile.downloadUrl)
        assertEquals("sha256:tile-a", tile.sourceHash)
        assertEquals(18432L, tile.bytesTotal)
    }

    @Test
    fun manifestMapAssetItemsMapToStyleAndGlyphDownloads() {
        val plan =
            OfflinePackageDownloadPlan.fromManifestJson(
                """
                {
                  "manifestId": "$MANIFEST_ID",
                  "manifestVersion": 18,
                  "packageItems": [],
                  "mapAssetItems": [
                    {
                      "itemKey": "style:osm-local",
                      "itemType": "STYLE",
                      "url": "/tiles/styles/osm-local.json",
                      "checksum": null,
                      "bytes": null
                    },
                    {
                      "itemKey": "glyph:Pretendard GOV:44032-44287",
                      "itemType": "GLYPH",
                      "url": "/tiles/fonts/Pretendard%20GOV/44032-44287.pbf",
                      "checksum": "sha256:glyph",
                      "bytes": 2048
                    },
                    {
                      "itemKey": "glyph:without-url",
                      "itemType": "GLYPH",
                      "checksum": "sha256:glyph"
                    }
                  ]
                }
                """.trimIndent()
            )

        assertEquals(
            listOf("style:osm-local", "glyph:Pretendard GOV:44032-44287"),
            plan!!.items.map { it.itemKey }
        )
        val style = plan.items.single { it.itemType == "STYLE" }
        assertEquals("/tiles/styles/osm-local.json", style.downloadUrl)
        assertEquals("", style.sourceHash)
        assertEquals(18, style.sourceVersion)
        assertNull(style.bytesTotal)
        val glyph = plan.items.single { it.itemType == "GLYPH" }
        assertEquals("/tiles/fonts/Pretendard%20GOV/44032-44287.pbf", glyph.downloadUrl)
        assertEquals("sha256:glyph", glyph.sourceHash)
        assertEquals(2048L, glyph.bytesTotal)
    }

    @Test
    fun blankOrMalformedManifestDoesNotCreateDownloadPlan() {
        assertNull(OfflinePackageDownloadPlan.fromManifestJson(""))
        assertNull(OfflinePackageDownloadPlan.fromManifestJson("""{"manifestId":"","packageItems":[]}"""))
        assertNull(OfflinePackageDownloadPlan.fromManifestJson("""{"manifestId":"$MANIFEST_ID"}"""))
    }

    private companion object {
        val INCIDENT_ID = incidentIdFixture("precinct-first-001")
        val POLICE_PHONE_ID = policePhoneIdFixture("precinct-001")
        val MANIFEST_ID = manifestIdFixture("precinct-first-rev-18")
    }
}
