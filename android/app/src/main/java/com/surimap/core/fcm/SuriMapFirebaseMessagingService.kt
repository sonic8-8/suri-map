package com.surimap.core.fcm

import android.content.Intent
import androidx.work.WorkManager
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.surimap.SuriMapApplication
import com.surimap.core.auth.OidcAccessTokenProvider
import com.surimap.core.database.SuriMapDatabaseProvider
import com.surimap.core.sync.LocalSyncPurgeHookAdapter
import com.surimap.core.sync.OutboxReplayScheduler
import com.surimap.core.sync.createAuthorAwareOutboxReplay
import com.surimap.feature.search.data.SearchPathLocationService
import com.surimap.ui.session.SuriMapSessionSnapshotStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SuriMapFirebaseMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        SharedPreferencesFcmRegistrationStateStore(applicationContext).savePendingToken(token)
    }

    // 버려진 메시지에 수색 차수 전환이 있었을 수 있다.
    override fun onDeletedMessages() {
        (application as? SuriMapApplication)?.notifyFcmMessagesDeleted()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        SearchAreaBoundaryFcmRouter.payload(message.data)?.let { payload ->
            SearchAreaBoundaryAlertNotification.showRemoteExit(applicationContext, payload)
            return
        }
        MarkerAlertFcmRouter.payload(message.data)?.let { payload ->
            if (MarkerAlertNotification.show(applicationContext, payload)) {
                sendBroadcast(MarkerAlertSignal.intent(packageName, payload))
            }
            return
        }
        IncidentClosedFcmRouter.payload(message.data)?.let { payload ->
            purgeIncidentLocalSync(payload)
            IncidentClosedNotification.show(applicationContext, payload)
            sendBroadcast(IncidentClosedSignal.intent(packageName, payload))
            return
        }
        OperationalPeriodTransitionedFcmRouter.payload(message.data)?.let { payload ->
            stopPreviousOperationalPeriodRecording(payload.incidentId, payload.fromOpId)
            // 이 업무폰에 저장한 사건의 수색 차수가 바뀌었을 때만 알린다. 다른 사건이면 어느 사건인지 알 수 없기 때문이다.
            if (
                SuriMapSessionSnapshotStore(applicationContext)
                    .moveToOperationalPeriod(payload.incidentId, payload.opId, payload.fromOpId)
            ) {
                OperationalPeriodTransitionedNotification.show(applicationContext, payload.opId)
            }
            sendBroadcast(OperationalPeriodTransitionedSignal.intent(packageName, payload))
            return
        }
        val refresh = IncidentAssignmentFcmRouter.refreshPayload(message.data) ?: return
        IncidentAssignmentNotification.show(applicationContext, refresh)
        sendBroadcast(
            Intent(IncidentAssignmentRefreshSignal.ACTION)
                .setPackage(packageName)
                .putExtra(IncidentAssignmentRefreshSignal.EXTRA_EVENT_TYPE, refresh.eventType)
                .putExtra(IncidentAssignmentRefreshSignal.EXTRA_INCIDENT_ID, refresh.incidentId)
        )
    }

    // 화면이 사라진 채 기록하고 있어도 이전 수색 차수의 수색 경로 기록이 이어지지 않도록 여기에서 멈춘다.
    // 메시지가 늦게 오거나 중복으로 오면 새 수색 차수의 기록이 이미 시작됐을 수 있다. 그래서 fromOpId의 기록만 멈춘다.
    private fun stopPreviousOperationalPeriodRecording(incidentId: String, fromOpId: String?) {
        val application = application as? SuriMapApplication ?: return
        serviceScope.launch {
            if (application.searchPathLocationRecorder.stopRecordingOf(incidentId, fromOpId)) {
                SearchPathLocationService.stop(applicationContext)
            }
        }
    }

    private fun purgeIncidentLocalSync(payload: IncidentClosedFcmPayload) {
        serviceScope.launch {
            val snapshot = SuriMapSessionSnapshotStore(applicationContext).load() ?: return@launch
            val policePhoneContext =
                snapshot.toPolicePhoneContext(accessToken = OidcAccessTokenProvider(applicationContext).accessToken())
                    ?: return@launch
            val database = SuriMapDatabaseProvider.database(applicationContext)
            val outboxReplay = createAuthorAwareOutboxReplay(applicationContext, policePhoneContext.apiBaseUrl)
            LocalSyncPurgeHookAdapter(
                outboxDao = database.outboxDao(),
                localWriteDraftDao = database.localWriteDraftDao(),
                searchRecordingStateDao = database.searchRecordingStateDao(),
                closeDrainReplay = outboxReplay,
                scheduleReplay = OutboxReplayScheduler(WorkManager.getInstance(applicationContext))::schedule,
                apiBaseUrl = policePhoneContext.apiBaseUrl
            ).handleIncidentClosed(
                incidentId = payload.incidentId,
                policePhoneId = policePhoneContext.policePhoneId,
                closedAt = payload.closedAt,
                purgeRunId = payload.purgeRunId
            )
        }
    }
}
