package com.surimap.feature.marker.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.surimap.SuriMapApplication
import com.surimap.core.database.SuriMapDatabaseProvider
import com.surimap.core.network.SuriMapApiClient
import com.surimap.core.sync.ClockSyncState
import com.surimap.core.sync.OutboxReplayScheduler
import com.surimap.core.sync.RoomSyncClient
import com.surimap.core.sync.SchedulingSyncClient
import com.surimap.core.sync.createOutboxAccessTokens
import java.util.concurrent.TimeUnit

class MarkerPhotoUploadScheduler(
    private val enqueueUniqueWork: (String, ExistingWorkPolicy, OneTimeWorkRequest) -> Unit
) {
    constructor(workManager: WorkManager) : this(
        { name, policy, request -> workManager.enqueueUniqueWork(name, policy, request) }
    )

    fun schedule(uploadId: String, apiBaseUrl: String) {
        val request =
            OneTimeWorkRequestBuilder<MarkerPhotoUploadWorker>()
                .setInputData(
                    workDataOf(
                        MarkerPhotoUploadWorker.KEY_UPLOAD_ID to uploadId,
                        MarkerPhotoUploadWorker.KEY_API_BASE_URL to apiBaseUrl
                    )
                )
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .build()
        enqueueUniqueWork("marker-photo-upload-$uploadId", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }
}

// 통신 문제나 서버의 일시 오류로 올리지 못하면 간격을 늘려 가며 다시 실행된다.
// 정해진 횟수만큼 실패하면 업로드 작업을 실패로 저장한다. 그 뒤에는 사용자가 화면에서 다시 시도한다.
class MarkerPhotoUploadWorker(appContext: Context, workerParameters: WorkerParameters) :
    CoroutineWorker(appContext, workerParameters) {

    override suspend fun doWork(): Result {
        val uploadId = inputData.getString(KEY_UPLOAD_ID)?.takeIf(String::isNotBlank) ?: return Result.failure()
        val apiBaseUrl = inputData.getString(KEY_API_BASE_URL)?.takeIf(String::isNotBlank) ?: return Result.failure()
        val lastAttempt = runAttemptCount + 1 >= MAX_ATTEMPTS
        return when (createUploader(apiBaseUrl).upload(uploadId, lastAttempt)) {
            MarkerPhotoUploadOutcome.Done -> Result.success()
            MarkerPhotoUploadOutcome.Retry -> Result.retry()
        }
    }

    private fun createUploader(apiBaseUrl: String): MarkerPhotoUploader {
        val database = SuriMapDatabaseProvider.database(applicationContext)
        val clockSyncState = (applicationContext as? SuriMapApplication)?.clockSyncState ?: ClockSyncState()
        val outboxReplayScheduler = OutboxReplayScheduler(WorkManager.getInstance(applicationContext))
        return MarkerPhotoUploader(
            dao = database.markerPhotoUploadDao(),
            outboxDao = database.outboxDao(),
            syncClient =
            SchedulingSyncClient(
                delegate = RoomSyncClient(database),
                scheduleReplay = outboxReplayScheduler::schedule,
                apiBaseUrl = apiBaseUrl
            ),
            apiClient = SuriMapApiClient(baseUrl = apiBaseUrl),
            accessTokenFor = createOutboxAccessTokens(applicationContext)::accessTokenFor,
            clockOffsetMs = clockSyncState::clockOffsetMs,
            clockSyncedAt = clockSyncState::clockSyncedAt
        )
    }

    companion object {
        const val KEY_UPLOAD_ID = "uploadId"
        const val KEY_API_BASE_URL = "apiBaseUrl"
        private const val MAX_ATTEMPTS = 8
    }
}
