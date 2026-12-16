package com.surimap.core.offline

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

data class OfflinePackageDownloadWorkRequest(
    val incidentId: String,
    val policePhoneId: String,
    val apiBaseUrl: String,
    val clockOffsetMs: Long? = null,
    val clockSyncedAt: String? = null
) {
    // 받는 도중에 버전이 또 올라도 같은 작업에서 최신 manifest를 이어 받도록, 이름에 manifest ID를 넣지 않는다.
    val uniqueWorkName: String =
        "offline-package-download-$incidentId-$policePhoneId"

    fun toWorkRequest(): OneTimeWorkRequest {
        val input =
            mutableListOf<Pair<String, Any?>>(
                OfflinePackageDownloadWorker.KEY_INCIDENT_ID to incidentId,
                OfflinePackageDownloadWorker.KEY_POLICE_PHONE_ID to policePhoneId,
                OfflinePackageDownloadWorker.KEY_API_BASE_URL to apiBaseUrl
            )
        clockOffsetMs?.let { input += OfflinePackageDownloadWorker.KEY_CLOCK_OFFSET_MS to it }
        clockSyncedAt?.let { input += OfflinePackageDownloadWorker.KEY_CLOCK_SYNCED_AT to it }
        return OneTimeWorkRequestBuilder<OfflinePackageDownloadWorker>()
            .setInputData(workDataOf(*input.toTypedArray()))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    private companion object {
        const val RETRY_BACKOFF_SECONDS = 10L
    }
}

class OfflinePackageDownloadScheduler(
    private val enqueueUniqueWork: (String, ExistingWorkPolicy, OneTimeWorkRequest) -> Unit
) {
    constructor(workManager: WorkManager) : this(
        { name, policy, request -> workManager.enqueueUniqueWork(name, policy, request) }
    )

    fun schedule(request: OfflinePackageDownloadWorkRequest) {
        enqueue(request, ExistingWorkPolicy.KEEP)
    }

    /** 사용자가 직접 다시 받을 때 쓴다. 다음 자동 재시도를 기다리지 않고 바로 받는다. */
    fun restart(request: OfflinePackageDownloadWorkRequest) {
        enqueue(request, ExistingWorkPolicy.REPLACE)
    }

    private fun enqueue(request: OfflinePackageDownloadWorkRequest, policy: ExistingWorkPolicy) {
        if (
            request.incidentId.isBlank() ||
            request.policePhoneId.isBlank() ||
            request.apiBaseUrl.isBlank()
        ) {
            return
        }
        enqueueUniqueWork(request.uniqueWorkName, policy, request.toWorkRequest())
    }
}
