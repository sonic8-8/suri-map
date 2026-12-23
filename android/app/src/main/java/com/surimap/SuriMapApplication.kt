package com.surimap

import android.app.Application
import androidx.work.WorkManager
import com.surimap.core.auth.loadFreshOidcAccessToken
import com.surimap.core.database.SuriMapDatabaseProvider
import com.surimap.core.location.AndroidLocationUpdates
import com.surimap.core.location.GpsLocationFix
import com.surimap.core.network.AuthPhoneApiClient
import com.surimap.core.network.SuriMapApiClient
import com.surimap.core.sync.AccountHeartbeatScheduler
import com.surimap.core.sync.ClockSyncState
import com.surimap.core.sync.OutboxReplayScheduler
import com.surimap.core.sync.RoomSyncClient
import com.surimap.core.sync.SchedulingSyncClient
import com.surimap.feature.search.data.SearchPathGpsBatchRecorder
import com.surimap.feature.search.data.SearchPathLocalRecorder
import com.surimap.feature.search.data.SearchPathLocationRecorder
import com.surimap.feature.search.data.SearchPathWriteContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.OkHttpClient

class SuriMapApplication : Application() {
    val clockSyncState = ClockSyncState()

    private val searchPathLocationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _searchPathLocationFixes = MutableSharedFlow<GpsLocationFix>(extraBufferCapacity = 1)
    val searchPathLocationFixes = _searchPathLocationFixes.asSharedFlow()

    // FCM 서버에 쌓인 메시지가 버려졌다는 신호다. 받는 화면이 없으면 버려진다. 이때는 사건에 들어갈 때 확인한다.
    private val _fcmMessagesDeleted = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val fcmMessagesDeleted = _fcmMessagesDeleted.asSharedFlow()

    private val accountHeartbeatScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val accountHeartbeatHttpClient by lazy { OkHttpClient() }

    // 로그아웃한 화면이 사라져도 FCM 정리가 끝나도록 앱 프로세스 범위에서 실행한다.
    val fcmLogoutScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // 로그인하거나 로그아웃한 계정의 미전송 기록 전송을 화면과 관계없이 예약하는 범위다.
    val accountSessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val accountHeartbeatScheduler by lazy {
        AccountHeartbeatScheduler(
            scope = accountHeartbeatScope,
            accessToken = { loadFreshOidcAccessToken(this) },
            send = { apiBaseUrl, request, accessToken ->
                AuthPhoneApiClient(
                    apiClient = SuriMapApiClient(baseUrl = apiBaseUrl, callFactory = accountHeartbeatHttpClient),
                    accessTokenProvider = { accessToken }
                ).heartbeat(request)
            }
        )
    }

    @Volatile
    private var searchRecordingApiBaseUrl = BuildConfig.SURI_MAP_API_BASE_URL

    val searchPathLocationUpdates by lazy {
        AndroidLocationUpdates(
            context = this,
            sampleIntervalMs = BuildConfig.SURI_MAP_LOCATION_SAMPLE_INTERVAL_MS
        )
    }

    val searchPathRecorder by lazy {
        val database = SuriMapDatabaseProvider.database(this)
        val replayScheduler = OutboxReplayScheduler(WorkManager.getInstance(this))
        SearchPathLocalRecorder(
            syncClient =
            SchedulingSyncClient(
                delegate = RoomSyncClient(database),
                scheduleReplay = replayScheduler::schedule,
                apiBaseUrl = { searchRecordingApiBaseUrl }
            ),
            clockOffsetMs = clockSyncState::clockOffsetMs,
            clockSyncedAt = clockSyncState::clockSyncedAt
        )
    }

    val searchPathLocationRecorder by lazy {
        SearchPathLocationRecorder(
            locationUpdates = searchPathLocationUpdates,
            batchRecorder = SearchPathGpsBatchRecorder(searchPathRecorder),
            coroutineScope = searchPathLocationScope,
            onFix = _searchPathLocationFixes::tryEmit
        )
    }

    fun notifyFcmMessagesDeleted() {
        _fcmMessagesDeleted.tryEmit(Unit)
    }

    fun configureSearchPathRecording(apiBaseUrl: String) {
        searchRecordingApiBaseUrl =
            apiBaseUrl
                .trim()
                .takeIf(String::isNotBlank)
                ?: BuildConfig.SURI_MAP_API_BASE_URL
    }

    suspend fun startSearchPathLocationRecording(context: SearchPathWriteContext, searchPathId: String) {
        searchPathLocationRecorder.start(context, searchPathId)
    }

    suspend fun stopSearchPathLocationRecording() {
        searchPathLocationRecorder.stop()
    }

    override fun onTerminate() {
        searchPathLocationScope.cancel()
        accountHeartbeatScope.cancel()
        fcmLogoutScope.cancel()
        accountSessionScope.cancel()
        super.onTerminate()
    }
}
