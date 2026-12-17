package com.surimap.core.offline

import android.app.Notification
import android.content.ComponentName
import android.content.pm.ServiceInfo
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.google.common.util.concurrent.ListenableFuture
import com.surimap.core.network.AccessTokenProvider
import com.surimap.core.sync.LocalSyncRuntime
import com.surimap.core.sync.OutboxReplayWorkRequest
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.policePhoneIdFixture
import java.util.concurrent.Executor
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflinePackageDownloadWorkerTest {

    @After
    fun tearDown() {
        OfflinePackageDownloadRuntime.installer = null
        LocalSyncRuntime.outboxReplayScheduler = null
        LocalSyncRuntime.accessTokenProvider = null
    }

    @Test
    fun workerDelegatesManifestInstallToRuntimeInstaller() = runBlocking {
        val installs = mutableListOf<OfflinePackageWorkerInstallRequest>()
        val replayRequests = mutableListOf<OutboxReplayWorkRequest>()
        OfflinePackageDownloadRuntime.installer =
            OfflinePackageWorkerInstaller { request ->
                installs += request
                OfflinePackageInstallResult.Installed
            }
        LocalSyncRuntime.outboxReplayScheduler = { request -> replayRequests += request }
        LocalSyncRuntime.accessTokenProvider = AccessTokenProvider { "bootstrap-token-1" }
        val worker =
            TestListenableWorkerBuilder<OfflinePackageDownloadWorker>(
                RuntimeEnvironment.getApplication()
            )
                .setInputData(
                    Data.Builder()
                        .putString("incidentId", INCIDENT_ID)
                        .putString("policePhoneId", POLICE_PHONE_ID)
                        .putLong("clockOffsetMs", 120L)
                        .putString("clockSyncedAt", "2026-05-11T06:00:00.120Z")
                        .build()
                )
                .build()

        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(
            OfflinePackageWorkerInstallRequest(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID,
                clockOffsetMs = 120L,
                clockSyncedAt = "2026-05-11T06:00:00.120Z"
            ),
            installs.single()
        )
        assertEquals(
            OutboxReplayWorkRequest(
                incidentId = INCIDENT_ID,
                policePhoneId = POLICE_PHONE_ID
            ),
            replayRequests.single()
        )
    }

    @Test
    fun incompleteInstallIsRetriedAndRejectedInstallIsNot() = runBlocking {
        LocalSyncRuntime.outboxReplayScheduler = {}
        LocalSyncRuntime.accessTokenProvider = AccessTokenProvider { "bootstrap-token-1" }

        OfflinePackageDownloadRuntime.installer =
            OfflinePackageWorkerInstaller { OfflinePackageInstallResult.Retry }
        assertEquals(ListenableWorker.Result.retry(), worker().doWork())

        OfflinePackageDownloadRuntime.installer =
            OfflinePackageWorkerInstaller { OfflinePackageInstallResult.Stopped }
        assertEquals(ListenableWorker.Result.failure(), worker().doWork())
    }

    @Test
    fun downloadRunsInForegroundWithProgressNotification() = runBlocking {
        LocalSyncRuntime.outboxReplayScheduler = {}
        LocalSyncRuntime.accessTokenProvider = AccessTokenProvider { "bootstrap-token-1" }
        var foregroundInfo: ForegroundInfo? = null
        var foregroundBeforeInstall = false
        OfflinePackageDownloadRuntime.installer =
            OfflinePackageWorkerInstaller {
                foregroundBeforeInstall = foregroundInfo != null
                OfflinePackageInstallResult.Installed
            }

        worker { info -> foregroundInfo = info }.doWork()

        assertTrue(foregroundBeforeInstall)
        val info = checkNotNull(foregroundInfo)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, info.foregroundServiceType)
        assertEquals("지도 데이터 받는 중", info.notification.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(info.notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        val application = RuntimeEnvironment.getApplication()
        val declared =
            application.packageManager.getServiceInfo(
                ComponentName(application, "androidx.work.impl.foreground.SystemForegroundService"),
                0
            )
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, declared.foregroundServiceType)
    }

    @Test
    fun downloadContinuesWhenForegroundIsNotAllowed() = runBlocking {
        LocalSyncRuntime.outboxReplayScheduler = {}
        LocalSyncRuntime.accessTokenProvider = AccessTokenProvider { "bootstrap-token-1" }
        OfflinePackageDownloadRuntime.installer =
            OfflinePackageWorkerInstaller { OfflinePackageInstallResult.Installed }

        val result = worker { throw IllegalStateException("not allowed") }.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
    }

    private fun worker(onForeground: (ForegroundInfo) -> Unit = {}) =
        TestListenableWorkerBuilder<OfflinePackageDownloadWorker>(
            RuntimeEnvironment.getApplication()
        )
            .setForegroundUpdater { _, _, info ->
                CompletedFuture(
                    FutureTask<Void> {
                        onForeground(info)
                        null
                    }.apply { run() }
                )
            }
            .setInputData(
                Data.Builder()
                    .putString("incidentId", INCIDENT_ID)
                    .putString("policePhoneId", POLICE_PHONE_ID)
                    .build()
            )
            .build()

    @Test
    fun workerFailsWhenRequiredInputIsMissing() = runBlocking {
        val worker =
            TestListenableWorkerBuilder<OfflinePackageDownloadWorker>(
                RuntimeEnvironment.getApplication()
            ).build()

        assertEquals(ListenableWorker.Result.failure(), worker.doWork())
    }

    private class CompletedFuture(task: FutureTask<Void>) :
        ListenableFuture<Void>,
        Future<Void> by task {
        override fun addListener(listener: Runnable, executor: Executor) = executor.execute(listener)
    }

    private companion object {
        val INCIDENT_ID = incidentIdFixture("precinct-first-001")
        val POLICE_PHONE_ID = policePhoneIdFixture("precinct-001")
    }
}
