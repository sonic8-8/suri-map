package com.surimap.core.offline

import com.surimap.testing.incidentIdFixture
import com.surimap.testing.manifestIdFixture
import com.surimap.testing.policePhoneIdFixture
import org.junit.Assert.assertEquals
import org.junit.Test

class OfflinePackageInstallationAggregateTest {

    @Test
    fun downloadedAndSkippedPackageItemsMakeReadyInstallation() {
        val aggregate =
            OfflinePackageInstallationAggregate.of(
                listOf(
                    item("incident-meta", "INCIDENT_META", "DOWNLOADED"),
                    item("tile-1", "TILE", "SKIPPED")
                )
            )

        assertEquals("READY", aggregate.status)
        assertEquals(2, aggregate.totalItems)
        assertEquals(2, aggregate.completedItems)
        assertEquals(true, aggregate.readyForOfflineUse)
    }

    @Test
    fun failedAndPendingPackageItemsMakePartialInstallation() {
        val aggregate =
            OfflinePackageInstallationAggregate.of(
                listOf(
                    item("incident-meta", "INCIDENT_META", "DOWNLOADED"),
                    item("marker-1", "INITIAL_MARKER", "FAILED"),
                    item("tile-1", "TILE", "PENDING", bytesTotal = 100, bytesDownloaded = 40)
                )
            )

        assertEquals("PARTIAL", aggregate.status)
        assertEquals(3, aggregate.totalItems)
        assertEquals(1, aggregate.completedItems)
        assertEquals(1, aggregate.failedItems)
        assertEquals(listOf("marker-1"), aggregate.failedItemKeys)
        assertEquals(false, aggregate.readyForOfflineUse)
    }

    @Test
    fun allFailedPackageItemsMakeFailedInstallation() {
        val aggregate =
            OfflinePackageInstallationAggregate.of(
                listOf(
                    item("marker-1", "INITIAL_MARKER", "FAILED"),
                    item("tile-1", "TILE", "FAILED")
                )
            )

        assertEquals("FAILED", aggregate.status)
        assertEquals(false, aggregate.readyForOfflineUse)
        assertEquals(2, aggregate.failedItems)
        assertEquals(listOf("marker-1", "tile-1"), aggregate.failedItemKeys)
    }

    @Test
    fun emptyPackageItemsMakeNotStartedInstallation() {
        val aggregate = OfflinePackageInstallationAggregate.of(emptyList())

        assertEquals("NOT_STARTED", aggregate.status)
        assertEquals(0, aggregate.totalItems)
        assertEquals(0, aggregate.completedItems)
        assertEquals(0, aggregate.failedItems)
        assertEquals(false, aggregate.readyForOfflineUse)
    }

    private fun item(
        itemKey: String,
        itemType: String,
        status: String,
        bytesTotal: Long? = null,
        bytesDownloaded: Long? = null
    ): OfflinePackageItemStatus = OfflinePackageItemStatus(
        incidentId = INCIDENT_ID,
        policePhoneId = POLICE_PHONE_ID,
        manifestId = MANIFEST_ID,
        manifestVersion = 18,
        itemKey = itemKey,
        itemType = itemType,
        status = status,
        sourceVersion = 18,
        sourceHash = "sha256:$itemKey",
        bytesTotal = bytesTotal,
        bytesDownloaded = bytesDownloaded
    )

    private companion object {
        val INCIDENT_ID = incidentIdFixture("precinct-first-001")
        val POLICE_PHONE_ID = policePhoneIdFixture("precinct-001")
        val MANIFEST_ID = manifestIdFixture("precinct-first-rev-18")
    }
}
