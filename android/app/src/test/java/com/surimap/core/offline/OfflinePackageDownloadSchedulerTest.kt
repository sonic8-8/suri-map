package com.surimap.core.offline

import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.policePhoneIdFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflinePackageDownloadSchedulerTest {

    @Test
    fun schedulesUniqueInstallWorkWithIncidentPolicePhoneAndApiBaseUrl() {
        val enqueued = mutableListOf<EnqueuedWork>()
        val scheduler =
            OfflinePackageDownloadScheduler { name, policy, request ->
                enqueued += EnqueuedWork(name, policy, request)
            }

        scheduler.schedule(
            OfflinePackageDownloadWorkRequest(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                apiBaseUrl = "https://suri-map.internal",
                clockOffsetMs = 120L,
                clockSyncedAt = "2026-05-11T06:00:00.120Z"
            )
        )

        val work = enqueued.single()
        assertEquals("offline-package-download-$INCIDENT_ID-$POLICE_PHONE_ID", work.name)
        assertEquals(ExistingWorkPolicy.KEEP, work.policy)
        assertEquals(INCIDENT_ID, work.request.workSpec.input.getString("incidentId"))
        assertEquals(POLICE_PHONE_ID, work.request.workSpec.input.getString("policePhoneId"))
        assertEquals("https://suri-map.internal", work.request.workSpec.input.getString("apiBaseUrl"))
        assertNull(work.request.workSpec.input.getString("accessToken"))
        assertEquals(120L, work.request.workSpec.input.getLong("clockOffsetMs", -1L))
        assertEquals("2026-05-11T06:00:00.120Z", work.request.workSpec.input.getString("clockSyncedAt"))
    }

    @Test
    fun downloadWaitsForNetworkAndRetriesWithBackoff() {
        val workSpec =
            OfflinePackageDownloadWorkRequest(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                apiBaseUrl = "https://suri-map.internal"
            ).toWorkRequest().workSpec

        assertEquals(NetworkType.CONNECTED, workSpec.constraints.requiredNetworkType)
        assertEquals(BackoffPolicy.LINEAR, workSpec.backoffPolicy)
        assertEquals(10_000L, workSpec.backoffDelayDuration)
    }

    @Test
    fun manualRestartReplacesWaitingDownload() {
        val enqueued = mutableListOf<EnqueuedWork>()
        val scheduler =
            OfflinePackageDownloadScheduler { name, policy, request ->
                enqueued += EnqueuedWork(name, policy, request)
            }

        scheduler.restart(
            OfflinePackageDownloadWorkRequest(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                apiBaseUrl = "https://suri-map.internal"
            )
        )

        assertEquals(ExistingWorkPolicy.REPLACE, enqueued.single().policy)
    }

    @Test
    fun sameIncidentAndPolicePhoneUseSameUniqueWorkName() {
        val first = OfflinePackageDownloadWorkRequest(
            incidentId = INCIDENT_ID,
            policePhoneId = POLICE_PHONE_ID,
            apiBaseUrl = "https://suri-map.internal"
        )
        val second = first.copy(apiBaseUrl = "https://suri-map.backup")

        assertEquals(first.uniqueWorkName, second.uniqueWorkName)
    }

    private data class EnqueuedWork(
        val name: String,
        val policy: ExistingWorkPolicy,
        val request: OneTimeWorkRequest
    )

    private companion object {
        val INCIDENT_ID = incidentIdFixture("precinct-first-001")
        val POLICE_PHONE_ID = policePhoneIdFixture("precinct-001")
    }
}
