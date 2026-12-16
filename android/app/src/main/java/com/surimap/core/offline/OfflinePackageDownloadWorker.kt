package com.surimap.core.offline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.surimap.BuildConfig
import com.surimap.MainActivity
import com.surimap.R
import com.surimap.core.auth.OidcAccessTokenProvider
import com.surimap.core.sync.LocalSyncRuntime
import com.surimap.core.sync.OutboxReplayScheduler
import com.surimap.core.sync.OutboxReplayWorkRequest
import kotlinx.coroutines.CancellationException

data class OfflinePackageWorkerInstallRequest(
    val incidentId: String,
    val policePhoneId: String,
    val apiBaseUrl: String = BuildConfig.SURI_MAP_API_BASE_URL,
    val clockOffsetMs: Long? = null,
    val clockSyncedAt: String? = null
)

enum class OfflinePackageInstallResult {
    Installed,
    Retry,
    Stopped
}

fun interface OfflinePackageWorkerInstaller {
    suspend fun install(request: OfflinePackageWorkerInstallRequest): OfflinePackageInstallResult
}

object OfflinePackageDownloadRuntime {
    var installer: OfflinePackageWorkerInstaller? = null
}

class OfflinePackageDownloadWorker(appContext: Context, workerParameters: WorkerParameters) :
    CoroutineWorker(appContext, workerParameters) {

    override suspend fun doWork(): Result {
        val incidentId = inputData.getString(KEY_INCIDENT_ID)?.takeIf(String::isNotBlank)
        val policePhoneId = inputData.getString(KEY_POLICE_PHONE_ID)?.takeIf(String::isNotBlank)
        val apiBaseUrl = inputData.getString(KEY_API_BASE_URL)
            ?.takeIf(String::isNotBlank)
            ?: BuildConfig.SURI_MAP_API_BASE_URL
        val clockOffsetMs = inputData.keyValueMap[KEY_CLOCK_OFFSET_MS] as? Long
        val clockSyncedAt = inputData.getString(KEY_CLOCK_SYNCED_AT)?.takeIf(String::isNotBlank)
        if (incidentId == null || policePhoneId == null) {
            return Result.failure()
        }
        val accessTokenProvider = LocalSyncRuntime.accessTokenProvider
            ?: OidcAccessTokenProvider(applicationContext)
        val request =
            OfflinePackageWorkerInstallRequest(
                incidentId = incidentId,
                policePhoneId = policePhoneId,
                apiBaseUrl = apiBaseUrl,
                clockOffsetMs = clockOffsetMs,
                clockSyncedAt = clockSyncedAt
            )
        val installer = OfflinePackageDownloadRuntime.installer
            ?: RoomOfflinePackageWorkerInstaller.fromContext(
                context = applicationContext,
                apiBaseUrl = apiBaseUrl,
                accessTokenProvider = accessTokenProvider
            )
        runInForeground()
        val installResult = installer.install(request)
        val replayRequest =
            OutboxReplayWorkRequest(
                incidentId = incidentId,
                policePhoneId = policePhoneId,
                apiBaseUrl = apiBaseUrl
            )
        LocalSyncRuntime.outboxReplayScheduler?.invoke(replayRequest)
            ?: OutboxReplayScheduler(WorkManager.getInstance(applicationContext)).schedule(
                replayRequest
            )
        return when (installResult) {
            OfflinePackageInstallResult.Installed -> Result.success()
            OfflinePackageInstallResult.Retry -> Result.retry()
            OfflinePackageInstallResult.Stopped -> Result.failure()
        }
    }

    // 일반 작업은 10분이 지나면 중단된다. 느린 통신에서도 끝까지 받도록 foreground 작업으로 실행한다.
    private suspend fun runInForeground() {
        try {
            setForeground(
                ForegroundInfo(
                    NOTIFICATION_ID,
                    progressNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: IllegalStateException) {
            // shortcut: 앱이 백그라운드에 있으면 foreground 작업으로 시작할 수 없어 일반 작업으로 받는다. 이때 10분 안에 받지 못하는 일이 생기면 나눠 받게 바꾼다.
        }
    }

    private fun progressNotification(): Notification {
        val context = applicationContext
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                context.getString(R.string.notification_offline_package_download_channel),
                NotificationManager.IMPORTANCE_LOW
            )
        )
        return NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_suri_assignment)
            .setContentTitle(context.getString(R.string.notification_offline_package_download_title))
            .setContentText(context.getString(R.string.notification_offline_package_download_text))
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    NOTIFICATION_ID,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val NOTIFICATION_CHANNEL_ID = "offline_package_download"
        private const val NOTIFICATION_ID = 11302
        const val KEY_INCIDENT_ID = "incidentId"
        const val KEY_POLICE_PHONE_ID = "policePhoneId"
        const val KEY_API_BASE_URL = "apiBaseUrl"
        const val KEY_CLOCK_OFFSET_MS = "clockOffsetMs"
        const val KEY_CLOCK_SYNCED_AT = "clockSyncedAt"
    }
}
