package com.surimap.ui

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.work.WorkManager
import com.surimap.BuildConfig
import com.surimap.SuriMapApplication
import com.surimap.core.auth.AccountLogout
import com.surimap.core.auth.AccountSessionLifecycle
import com.surimap.core.auth.EntryCheckAccessTokenProvider
import com.surimap.core.auth.KeycloakLogoutRequest
import com.surimap.core.auth.KeycloakTokenClient
import com.surimap.core.auth.OfflineTokenRevocationWorker
import com.surimap.core.auth.OfflineTokenStore
import com.surimap.core.auth.OidcSessionStateStore
import com.surimap.core.auth.keycloakLogoutClosed
import com.surimap.core.auth.openKeycloakLogout
import com.surimap.core.database.MarkerPhotoUploadPurpose
import com.surimap.core.database.OfflinePackageInstallationDao
import com.surimap.core.database.OfflinePackageInstallationEntity
import com.surimap.core.database.OfflinePackageItemStatusEntity
import com.surimap.core.database.OutboxDao
import com.surimap.core.database.SuriMapDatabaseProvider
import com.surimap.core.fcm.FcmRegistrationCoordinator
import com.surimap.core.fcm.FirebaseMessagingTokenProvider
import com.surimap.core.fcm.IncidentAssignmentRefreshSignal
import com.surimap.core.fcm.IncidentClosedFcmPayload
import com.surimap.core.fcm.IncidentClosedSignal
import com.surimap.core.fcm.MarkerAlertSignal
import com.surimap.core.fcm.NoFcmTokenProvider
import com.surimap.core.fcm.OperationalPeriodTransitionedNotification
import com.surimap.core.fcm.OperationalPeriodTransitionedSignal
import com.surimap.core.fcm.SearchAreaBoundaryAlertNotification
import com.surimap.core.fcm.SharedPreferencesFcmRegistrationStateStore
import com.surimap.core.incident.IncidentReadRepository
import com.surimap.core.location.AndroidLocationUpdates
import com.surimap.core.location.GpsLocationFix
import com.surimap.core.map.MapLibreMapHost
import com.surimap.core.map.MapLibreMapViewHandle
import com.surimap.core.map.MapLibreRuntimeMapState
import com.surimap.core.map.MapLibreViewportBounds
import com.surimap.core.map.SearchMapRevisionQuery
import com.surimap.core.map.SearchMapRevisionRepository
import com.surimap.core.map.changedCurrentOpIdOrNull
import com.surimap.core.map.rememberMapLibreMapViewHandle
import com.surimap.core.marker.MarkerRepository
import com.surimap.core.network.AccessTokenProvider
import com.surimap.core.network.AuthPhoneApiClient
import com.surimap.core.network.NoAccessTokenProvider
import com.surimap.core.network.SuriMapApiClient
import com.surimap.core.network.SyncApiClient
import com.surimap.core.network.connectionRestored
import com.surimap.core.offline.OfflinePackageDownloadScheduler
import com.surimap.core.offline.OfflinePackageDownloadWorkRequest
import com.surimap.core.offline.OfflinePackageItemStatus
import com.surimap.core.offline.OfflinePackageManifestQuery
import com.surimap.core.offline.OfflinePackageRepository
import com.surimap.core.offline.OfflinePackageVersionWatcher
import com.surimap.core.offline.manifestVersionOrNull
import com.surimap.core.offline.slowManifestApiClient
import com.surimap.core.offline.toOfflinePackageInstallationStatus
import com.surimap.core.offline.toOfflinePackageItemStatusEntity
import com.surimap.core.operationalperiod.ActiveDutyStore
import com.surimap.core.operationalperiod.DutyShiftQuery
import com.surimap.core.operationalperiod.DutyShiftRepository
import com.surimap.core.operationalperiod.HandoverMemoRepository
import com.surimap.core.operationalperiod.HandoverTimelineReadRepository
import com.surimap.core.operationalperiod.OperationalPeriodReadRepository
import com.surimap.core.operationalperiod.SearchHistorySummaryReadRepository
import com.surimap.core.path.SearchPathRepository
import com.surimap.core.searcharea.SearchAreaReadRepository
import com.surimap.core.sync.AccountHeartbeatHolder
import com.surimap.core.sync.AccountHeartbeatScheduler
import com.surimap.core.sync.AccountHeartbeatTarget
import com.surimap.core.sync.ClockSyncState
import com.surimap.core.sync.LocalSyncPurgeHookAdapter
import com.surimap.core.sync.LocalWarningMonitor
import com.surimap.core.sync.LocalWarningSignals
import com.surimap.core.sync.LocalWarningSnapshot
import com.surimap.core.sync.LocalWarningUiState
import com.surimap.core.sync.OutboxReplayResult
import com.surimap.core.sync.OutboxReplayScheduler
import com.surimap.core.sync.OutboxReplayWorkRequest
import com.surimap.core.sync.PackageAvailabilityInputAdapter
import com.surimap.core.sync.RoomOutboxReplay
import com.surimap.core.sync.RoomOutboxRequeue
import com.surimap.core.sync.RoomSyncClient
import com.surimap.core.sync.SchedulingSyncClient
import com.surimap.core.sync.createAuthorAwareOutboxReplay
import com.surimap.feature.alert.ui.IncidentAlertUiState
import com.surimap.feature.alert.ui.IncidentFcmPayload
import com.surimap.feature.alert.ui.IncidentFcmRoute
import com.surimap.feature.alert.ui.IncidentFcmRouteMapper
import com.surimap.feature.bootstrap.data.AndroidManagedConfigurationReader
import com.surimap.feature.bootstrap.data.AndroidOidcLoginClient
import com.surimap.feature.bootstrap.data.AuthBootstrapCoordinator
import com.surimap.feature.bootstrap.data.AuthBootstrapEnvironmentCheck
import com.surimap.feature.bootstrap.data.AuthBootstrapServerCheck
import com.surimap.feature.bootstrap.data.ManagedPolicePhoneConfig
import com.surimap.feature.bootstrap.data.NetworkAuthBootstrapEnvironmentCheck
import com.surimap.feature.bootstrap.data.NetworkPolicePhoneBootstrapServerCheck
import com.surimap.feature.bootstrap.data.OfflineSearchInvalidReason
import com.surimap.feature.bootstrap.data.OfflineSearchRecoveryRevalidator
import com.surimap.feature.bootstrap.data.OfflineSearchRevalidationResult
import com.surimap.feature.bootstrap.data.OfflineStartupState
import com.surimap.feature.bootstrap.data.OfflineStartupStateLoader
import com.surimap.feature.bootstrap.data.OidcLoginSession
import com.surimap.feature.bootstrap.data.OidcSessionRefreshResult
import com.surimap.feature.bootstrap.data.decideBootstrapOidcSession
import com.surimap.feature.bootstrap.data.refreshOidcSessionBeforeBootstrap
import com.surimap.feature.bootstrap.ui.AuthBootstrapOutcome
import com.surimap.feature.bootstrap.ui.AuthBootstrapScreen
import com.surimap.feature.bootstrap.ui.AuthBootstrapUiState
import com.surimap.feature.handover.data.DutyHandoverStateLoader
import com.surimap.feature.handover.data.DutyShiftLocalRecorder
import com.surimap.feature.handover.data.DutyShiftWriteContext
import com.surimap.feature.handover.data.DutyShiftWriteResult
import com.surimap.feature.handover.data.HandoverMemoInput
import com.surimap.feature.handover.data.HandoverMemoLocalRecorder
import com.surimap.feature.handover.data.HandoverSessionContext
import com.surimap.feature.handover.data.HandoverWriteContext
import com.surimap.feature.handover.data.HandoverWriteResult
import com.surimap.feature.handover.ui.DutyHandoverScreen
import com.surimap.feature.handover.ui.DutyHandoverScreenMode
import com.surimap.feature.handover.ui.DutyHandoverTab
import com.surimap.feature.handover.ui.HandoverMemoScreen
import com.surimap.feature.handover.ui.HandoverMemoTarget
import com.surimap.feature.handover.ui.HandoverMemoUiState
import com.surimap.feature.handover.ui.HandoverPromptUiState
import com.surimap.feature.handover.ui.HandoverReplayControlUiState
import com.surimap.feature.incidents.data.IncidentEntryCoordinator
import com.surimap.feature.incidents.data.IncidentEntryResult
import com.surimap.feature.incidents.data.IncidentListStateLoader
import com.surimap.feature.incidents.data.IncidentSessionContextResolver
import com.surimap.feature.incidents.data.RoomIncidentSummaryStore
import com.surimap.feature.incidents.ui.AccountMenuState
import com.surimap.feature.incidents.ui.AssignedIncidentUiModel
import com.surimap.feature.incidents.ui.IncidentAssignmentUiState
import com.surimap.feature.incidents.ui.IncidentHomeMapDataStatus
import com.surimap.feature.incidents.ui.IncidentHomeScreen
import com.surimap.feature.incidents.ui.IncidentHomeUiState
import com.surimap.feature.incidents.ui.IncidentListScreen
import com.surimap.feature.incidents.ui.IncidentListUiState
import com.surimap.feature.incidents.ui.IncidentPackageStatus
import com.surimap.feature.incidents.ui.SignedInAccountUiModel
import com.surimap.feature.marker.data.MarkerCreatePhotoInput
import com.surimap.feature.marker.data.MarkerDetailSessionContext
import com.surimap.feature.marker.data.MarkerDetailStateLoader
import com.surimap.feature.marker.data.MarkerLocalRecorder
import com.surimap.feature.marker.data.MarkerLocation
import com.surimap.feature.marker.data.MarkerPhotoPayloadReader
import com.surimap.feature.marker.data.MarkerPhotoUploadPayload
import com.surimap.feature.marker.data.MarkerPhotoUploadScheduler
import com.surimap.feature.marker.data.MarkerPhotoUploadStore
import com.surimap.feature.marker.data.MarkerUpsertInput
import com.surimap.feature.marker.data.MarkerWriteContext
import com.surimap.feature.marker.data.MarkerWriteResult
import com.surimap.feature.marker.ui.MarkerCreateBottomSheet
import com.surimap.feature.marker.ui.MarkerCreateSheetUiState
import com.surimap.feature.marker.ui.MarkerDetailScreen
import com.surimap.feature.marker.ui.MarkerDetailUiState
import com.surimap.feature.marker.ui.MarkerSaveStatus
import com.surimap.feature.marker.ui.MarkerType
import com.surimap.feature.marker.ui.observeMarkerSaveStatus
import com.surimap.feature.marker.ui.refreshedWith
import com.surimap.feature.marker.ui.toCreatePhotoUiStates
import com.surimap.feature.marker.ui.toDetailPhotoUiStates
import com.surimap.feature.marker.ui.toMarkerSaveStatus
import com.surimap.feature.marker.ui.withCurrentLocation
import com.surimap.feature.marker.ui.withManualLocation
import com.surimap.feature.offline.data.OfflinePackageStateLoader
import com.surimap.feature.offline.ui.OfflinePackageScreen
import com.surimap.feature.offline.ui.OfflinePackageUiState
import com.surimap.feature.outbox.data.BlockedOutboxQuery
import com.surimap.feature.outbox.data.BlockedOutboxRetry
import com.surimap.feature.outbox.data.BlockedOutboxStateLoader
import com.surimap.feature.outbox.ui.BlockedOutboxRetryNotice
import com.surimap.feature.outbox.ui.BlockedOutboxScreen
import com.surimap.feature.outbox.ui.BlockedOutboxUiState
import com.surimap.feature.search.data.RoomSearchMapResponseCache
import com.surimap.feature.search.data.RoomSearchRecordingStateStore
import com.surimap.feature.search.data.SearchAreaBoundaryAlertLocalRecorder
import com.surimap.feature.search.data.SearchDutyCoordinator
import com.surimap.feature.search.data.SearchMapSessionContext
import com.surimap.feature.search.data.SearchMapStateLoader
import com.surimap.feature.search.data.SearchPathLocalRecorder
import com.surimap.feature.search.data.SearchPathLocationRecorder
import com.surimap.feature.search.data.SearchPathLocationService
import com.surimap.feature.search.data.SearchPathWriteContext
import com.surimap.feature.search.data.SearchPathWriteResult
import com.surimap.feature.search.data.SearchRecordingSessionState
import com.surimap.feature.search.data.SearchStartResult
import com.surimap.feature.search.domain.AssignedSearchAreaBoundary
import com.surimap.feature.search.domain.SearchAreaBoundaryFix
import com.surimap.feature.search.domain.SearchAreaBoundaryMonitor
import com.surimap.feature.search.domain.SearchAreaBoundarySignal
import com.surimap.feature.search.ui.SearchLayerKind
import com.surimap.feature.search.ui.SearchLifecycleStatus
import com.surimap.feature.search.ui.SearchMapLayerUiState
import com.surimap.feature.search.ui.SearchMapScreen
import com.surimap.feature.search.ui.SearchMapSyncStatus
import com.surimap.feature.search.ui.SearchMapUiState
import com.surimap.feature.search.ui.SearchMapViewportBounds
import com.surimap.feature.showcase.ui.ShowcaseScreen
import com.surimap.ui.components.PoliButton
import com.surimap.ui.components.PoliButtonVariant
import com.surimap.ui.components.PoliCard
import com.surimap.ui.navigation.IncidentContext
import com.surimap.ui.navigation.IncidentEntryState
import com.surimap.ui.navigation.IncidentSessionState
import com.surimap.ui.navigation.MarkerDetailDeepLink
import com.surimap.ui.navigation.PolicePhoneBackNavigation
import com.surimap.ui.navigation.PolicePhoneBottomNavItem
import com.surimap.ui.navigation.PolicePhoneBottomNavigation
import com.surimap.ui.navigation.PolicePhoneContext
import com.surimap.ui.navigation.PolicePhoneRoute
import com.surimap.ui.navigation.PolicePhoneRoutes
import com.surimap.ui.navigation.SearchMapDeepLink
import com.surimap.ui.navigation.accessTokenProvider
import com.surimap.ui.navigation.accountIdClaim
import com.surimap.ui.navigation.offlineStartupAccountId
import com.surimap.ui.session.SuriMapSessionSnapshotStore
import com.surimap.ui.theme.PoliBgBase
import com.surimap.ui.theme.PoliBgInput
import com.surimap.ui.theme.PoliBgSurface
import com.surimap.ui.theme.PoliBorder
import com.surimap.ui.theme.PoliDimens
import com.surimap.ui.theme.PoliFgMuted
import com.surimap.ui.theme.PoliPrimary
import com.surimap.ui.theme.PoliPrimaryFg
import com.surimap.ui.theme.PoliPrimaryFillSoft
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val AUTH_BOOTSTRAP_LOG_TAG = "AuthBootstrap"
private const val ACCESS_TOKEN_REFRESH_SKEW_MS = 60_000L
private const val ACCESS_TOKEN_REFRESH_FALLBACK_MS = 4 * 60 * 1_000L
private const val ACCESS_TOKEN_REFRESH_RETRY_MS = 30_000L
private const val SEARCH_MAP_SERVER_REFRESH_MS = 10_000L
private const val OFFLINE_PACKAGE_VERSION_CHECK_MS = 60_000L
private const val HANDOVER_PROMPT_PREFS_NAME = "suri_map_handover_prompt_seen"
private val SearchRecordingSessionStateSaver =
    listSaver<MutableState<SearchRecordingSessionState>, Any>(
        save = { state ->
            val value = state.value
            listOf(
                value.lifecycleOverride?.name.orEmpty(),
                value.activeLocalSearchPathId.orEmpty(),
                value.activeStartedAtMs ?: -1L,
                value.accumulatedElapsedMs
            )
        },
        restore = { values ->
            mutableStateOf(
                SearchRecordingSessionState(
                    lifecycleOverride =
                    (values[0] as String)
                        .takeIf(String::isNotBlank)
                        ?.let(SearchLifecycleStatus::valueOf),
                    activeLocalSearchPathId = (values[1] as String).takeIf(String::isNotBlank),
                    activeStartedAtMs = (values[2] as Long).takeIf { it >= 0L },
                    accumulatedElapsedMs = values[3] as Long
                )
            )
        }
    )

private val HandoverMemoUiStateSaver =
    listSaver<MutableState<HandoverMemoUiState>, Any>(
        save = { state ->
            val value = state.value
            listOf(
                value.title,
                value.subtitle,
                value.selectedTarget.name,
                value.selectedTargetTitle,
                value.selectedTargetSubtitle,
                value.memoText,
                value.offline,
                value.incidentClosed,
                value.maxLength
            )
        },
        restore = { values ->
            mutableStateOf(
                HandoverMemoUiState(
                    title = values[0] as String,
                    subtitle = values[1] as String,
                    selectedTarget = HandoverMemoTarget.valueOf(values[2] as String),
                    selectedTargetTitle = values[3] as String,
                    selectedTargetSubtitle = values[4] as String,
                    memoText = values[5] as String,
                    offline = values[6] as Boolean,
                    saving = false,
                    incidentClosed = values[7] as Boolean,
                    maxLength = values[8] as Int
                )
            )
        }
    )

@Composable
fun SuriMapApp() {
    if (BuildConfig.SURI_MAP_DEBUG_SHOWCASE) {
        ShowcaseScreen(modifier = Modifier.fillMaxSize())
        return
    }
    val context = LocalContext.current.applicationContext
    val application = context as SuriMapApplication
    val navController = rememberNavController()
    var assignmentRefreshNonce by remember { mutableStateOf(0) }
    val sessionSnapshotStore = remember(context) { SuriMapSessionSnapshotStore(context) }
    val oidcSessionStateStore = remember(context) { OidcSessionStateStore(context) }
    val accountSessions = remember(application, oidcSessionStateStore) {
        accountSessionLifecycle(application, oidcSessionStateStore)
    }
    var oidcAuthStateJson by remember(accountSessions) {
        mutableStateOf(accountSessions.screenSessionWithOfflineToken())
    }
    val persistedOidcSession = remember(oidcAuthStateJson) {
        AndroidOidcLoginClient.sessionFromAuthStateJson(oidcAuthStateJson)
    }
    val persistedSessionSnapshot = remember(sessionSnapshotStore) { sessionSnapshotStore.load() }
    val incidentEntryState =
        rememberSaveable(saver = IncidentEntryStateSaver) { IncidentEntryState() }
    val incidentSessionState =
        remember {
            IncidentSessionState(
                entry = incidentEntryState,
                initialIncidentContext =
                persistedSessionSnapshot?.toIncidentContext() ?: debugMapOnlyIncidentContext(),
                initialPolicePhoneContext =
                persistedSessionSnapshot?.toPolicePhoneContext(
                    accessToken = persistedOidcSession?.accessToken,
                    accessTokenExpiresAtEpochMs = persistedOidcSession?.accessTokenExpiresAtEpochMs,
                    idToken = persistedOidcSession?.idToken
                ) ?: debugMapOnlyPolicePhoneContext()
            )
        }
    val accountLogout = remember(application, accountSessions, oidcSessionStateStore) {
        AccountLogout(
            screenSessions = oidcSessionStateStore,
            accountSessions = accountSessions,
            keycloak = KeycloakTokenClient(),
            startFcmCleanup = { accessToken ->
                val config = AndroidManagedConfigurationReader(context = application).read()
                startFcmLogoutCleanup(
                    application = application,
                    apiBaseUrl = config.apiBaseUrl,
                    policePhoneId = config.policePhoneId.orEmpty(),
                    accessToken = accessToken
                )
            }
        )
    }
    // 로그아웃 절차 가운데 화면 세션 정리까지를 실행하는 함수다. Keycloak 로그아웃 화면과 새 로그인 화면은 접속 확인 화면에서 열린다.
    val logOutAccount = {
        val request = accountLogout.logOut()
        incidentSessionState.clearPolicePhoneContext()
        oidcAuthStateJson = null
        request
    }
    // 사용자가 사건 선택 화면에서 로그아웃하면 접속 확인 화면으로 이동한다. 그 뒤 이 요청으로 Keycloak 로그아웃 화면이 열린다.
    var pendingKeycloakLogout by remember { mutableStateOf<KeycloakLogoutRequest?>(null) }
    val clockSyncState = application.clockSyncState
    var incidentClosed by remember { mutableStateOf<IncidentClosedOverlayState?>(null) }
    var blockedQueue by remember { mutableStateOf<BlockedQueueToastState?>(null) }
    // 앞사람이 "확인"을 누르지 않은 미전송 알림을 다른 사람에게 보이지 않도록 계정이 바뀌면 비운다.
    var handoverMemoSaved by remember(incidentSessionState.policePhoneContext?.accountId) {
        mutableStateOf<HandoverMemoSavedToastState?>(null)
    }
    var searchPathEnded by remember(incidentSessionState.policePhoneContext?.accountId) {
        mutableStateOf<SearchPathEndedToastState?>(null)
    }
    var markerAlert by remember { mutableStateOf<IncidentAlertUiState?>(null) }
    var operationalPeriodTransitioned by remember { mutableStateOf(false) }
    var showIncidentExitConfirm by remember { mutableStateOf(false) }
    var searchMapViewportByIncident by remember { mutableStateOf<Map<String, SearchMapViewportBounds>>(emptyMap()) }
    // 이전 계정에 배정된 수색 구역이 다음 계정의 지도에 강조되지 않도록 계정이 바뀌면 비워지게 했다.
    // 앞사람의 미전송 마커와 건수가 남은 지도 상태를 다른 사람에게 보이지 않도록 계정이 바뀌면 비운다.
    var searchMapStateByIncident by remember(incidentSessionState.policePhoneContext?.accountId) {
        mutableStateOf<Map<String, SearchMapUiState>>(emptyMap())
    }
    val searchRecordingContext =
        incidentSessionState.incidentContext.toSearchMapSessionContext(incidentSessionState.policePhoneContext)
    var recordingSession by rememberSaveable(
        searchRecordingContext.incidentId,
        searchRecordingContext.currentOpId,
        searchRecordingContext.policePhoneId,
        searchRecordingContext.accountId,
        saver = SearchRecordingSessionStateSaver
    ) {
        mutableStateOf(SearchRecordingSessionState())
    }
    var latestRecordingLocationFix by remember(
        searchRecordingContext.incidentId,
        searchRecordingContext.accountId
    ) {
        mutableStateOf<GpsLocationFix?>(null)
    }
    val searchRecordingDatabase = remember(context) { SuriMapDatabaseProvider.database(context) }
    val offlineStartupStateLoader = remember(searchRecordingDatabase) {
        OfflineStartupStateLoader(
            incidentSummaryDao = searchRecordingDatabase.incidentSummaryDao(),
            searchRecordingStateDao = searchRecordingDatabase.searchRecordingStateDao()
        )
    }
    val startupAccountId = incidentSessionState.policePhoneContext.offlineStartupAccountId()
    var offlineStartupState by remember(startupAccountId) {
        mutableStateOf<OfflineStartupState?>(null)
    }
    var offlineStartupHandled by remember(startupAccountId) { mutableStateOf(false) }
    // 앱을 다시 켰을 때 이어 갈 수색이다. 그 사건에 들어간 뒤에 적용한다.
    var pendingRecoveredSearch by remember(startupAccountId) {
        mutableStateOf<OfflineStartupState.SearchMap?>(null)
    }
    var recoveredSearchValidated by remember(startupAccountId) { mutableStateOf(false) }
    val searchRecordingApiBaseUrl =
        incidentSessionState.policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL
    val searchRecoveryAccessTokenProvider = incidentSessionState.policePhoneContext.accessTokenProvider()
    val offlineSearchRecoveryRevalidator =
        remember(
            searchRecordingApiBaseUrl,
            incidentSessionState.policePhoneContext?.accessToken
        ) {
            OfflineSearchRecoveryRevalidator(
                assignedIncidents = {
                    IncidentReadRepository(
                        apiClient = SuriMapApiClient(baseUrl = searchRecordingApiBaseUrl),
                        accessTokenProvider = searchRecoveryAccessTokenProvider
                    ).list(status = "OPEN")
                },
                operationalPeriods = { incidentId ->
                    OperationalPeriodReadRepository(
                        apiClient = SuriMapApiClient(baseUrl = searchRecordingApiBaseUrl),
                        accessTokenProvider = searchRecoveryAccessTokenProvider
                    ).list(incidentId)
                }
            )
        }
    val searchPathRecorder =
        remember(application, searchRecordingApiBaseUrl) {
            application.configureSearchPathRecording(searchRecordingApiBaseUrl)
            application.searchPathRecorder
        }
    val searchPathLocationUpdates = application.searchPathLocationUpdates
    val searchPathLocationRecorder = application.searchPathLocationRecorder
    // 사건에서 나가지 않고 새 수색 차수로 넘어간다. 이전 수색 차수의 수색 경로 기록을 멈추고 그 수색 차수의 지도 상태를 비운다.
    // opId를 모르면 null로 넘긴다. 다시 들어갈 때 서버의 현재 수색 차수를 확인한다.
    val appLifecycle = LocalLifecycleOwner.current.lifecycle
    val afterOperationalPeriodMove: suspend (
        String,
        String?,
        String?,
        Boolean
    ) -> Unit = { incidentId, opId, previousOpId, moved ->
        // 들어가기 확인이나 60초 확인으로 옮긴 경우에도 화면을 꺼 둔 경찰관이 시스템 알림으로 알 수 있다.
        // FCM 브로드캐스트로 옮긴 경우에는 FCM 처리에서 이미 같은 전환의 알림이 올라가 있다.
        // 같은 opId의 알림은 하나로 합쳐진다. 소리와 진동도 한 번만 난다.
        if (
            OperationalPeriodTransitionedNotification.shouldShowAfterMove(
                moved = moved,
                appResumed = appLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            )
        ) {
            OperationalPeriodTransitionedNotification.show(context, opId)
        }
        if (moved) {
            recordingSession = SearchRecordingSessionState()
            pendingRecoveredSearch = null
            searchMapStateByIncident = searchMapStateByIncident - incidentId
            operationalPeriodTransitioned = true
            val accountId = incidentSessionState.policePhoneContext?.accountId
            withContext(NonCancellable) {
                searchPathLocationRecorder.stopRecordingOf(incidentId, previousOpId)
                accountId?.let { offlineStartupStateLoader.clearRecoveredSearch(it, incidentId) }
            }
        }
    }
    val moveToOperationalPeriod: suspend (String, String?) -> Unit = { incidentId, opId ->
        val previousOpId =
            incidentSessionState.incidentContext?.takeIf { it.incidentId == incidentId }?.currentOpId
        val moved = incidentSessionState.moveToOperationalPeriod(incidentId, opId)
        afterOperationalPeriodMove(incidentId, opId, previousOpId, moved)
    }
    val moveByTransitionMessage: suspend (String, String, String?) -> Unit = { incidentId, opId, fromOpId ->
        val moved = incidentSessionState.moveByTransitionMessage(incidentId, opId, fromOpId)
        afterOperationalPeriodMove(incidentId, opId, fromOpId, moved)
    }
    val onDutyEnded: (String) -> Unit = { incidentId ->
        recordingSession = recordingSession.stop(System.currentTimeMillis())
        searchMapStateByIncident = searchMapStateByIncident - incidentId
    }
    val activeRecordingSearchPathId = recordingSession.effectiveSearchPathId(serverActiveSearchPathId = null)
    val shouldCollectRecordingGps = recordingSession.shouldCollectGps(serverActiveSearchPathId = null)
    val searchMapViewHandle = rememberMapLibreMapViewHandle(incidentSessionState.incidentContext?.incidentId)
    // 오프라인 패키지로 저장한 지도 상태를 확인 화면이 떠 있는 동안 읽어 둔다.
    // 이 상태의 viewportBounds로 가린 지도의 카메라를 옮겨 타일을 미리 읽는다. 사건 화면을 처음 그릴 때도 이 상태를 쓴다.
    // 이 사건을 이미 열었던 경우에는 보던 상태와 위치를 그대로 쓰도록 읽지 않는다.
    var preparedSearchMapState by remember(incidentSessionState.policePhoneContext?.accountId) {
        mutableStateOf<Pair<Pair<String, String?>, SearchMapUiState>?>(null)
    }
    // 사건 화면이 열리면 비운다. 처음 그릴 때만 쓰고, 나중에 다시 그려질 때 오래된 상태로 돌아가지 않게 한다.
    // 화면이 열리면 읽던 것도 취소된다.
    LaunchedEffect(
        searchMapViewHandle.preparationAllowed,
        incidentSessionState.screensOpen,
        searchRecordingContext.incidentId,
        searchRecordingContext.currentOpId,
        searchRecordingContext.accountId
    ) {
        preparedSearchMapState = null
        val incidentId = searchRecordingContext.incidentId?.takeIf(String::isNotBlank) ?: return@LaunchedEffect
        if (!searchMapViewHandle.preparationAllowed || incidentSessionState.screensOpen) return@LaunchedEffect
        if (incidentId in searchMapStateByIncident || incidentId in searchMapViewportByIncident) return@LaunchedEffect
        val cached =
            SearchMapStateLoader(
                outboxSummary = searchRecordingDatabase.outboxDao()::statusSummary,
                pendingMarkers = searchRecordingDatabase.localMarkerDao()::findPendingByIncidentAndPolicePhone,
                responseCache = RoomSearchMapResponseCache(searchRecordingDatabase)
            ).cached(searchRecordingContext) ?: return@LaunchedEffect
        preparedSearchMapState = (incidentId to searchRecordingContext.currentOpId) to cached
    }
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = PolicePhoneRoutes.fromNavigationRoute(currentBackStackEntry?.destination?.route)
    val showIncidentBottomNavigation =
        PolicePhoneBottomNavigation.shouldShow(
            currentRoute = currentRoute,
            incidentScreensOpen =
            incidentSessionState.screensOpen ||
                (BuildConfig.SURI_MAP_DEBUG_MAP_ONLY && incidentSessionState.incidentContext != null)
        )
    val selectedBottomNavigationRoute = PolicePhoneBottomNavigation.selectedRouteFor(currentRoute)

    LaunchedEffect(
        application,
        searchRecordingContext.incidentId,
        searchRecordingContext.accountId
    ) {
        application.searchPathLocationFixes.collect { fix ->
            latestRecordingLocationFix = fix
        }
    }

    LaunchedEffect(offlineStartupStateLoader, startupAccountId) {
        offlineStartupState = offlineStartupStateLoader.load(startupAccountId)
    }

    LaunchedEffect(offlineStartupState, incidentSessionState.incidentContext) {
        if (offlineStartupHandled) {
            return@LaunchedEffect
        }
        when (val startupState = offlineStartupState) {
            OfflineStartupState.IncidentList -> {
                incidentSessionState.clearIncidentContext()
                offlineStartupHandled = true
                navController.navigateToIncidentListRoot()
            }

            is OfflineStartupState.SearchMap -> {
                if (incidentSessionState.incidentContext != startupState.incidentContext) {
                    incidentSessionState.activateIncidentContext(startupState.incidentContext)
                    return@LaunchedEffect
                }
                pendingRecoveredSearch = startupState
                offlineStartupHandled = true
                navController.navigate(PolicePhoneRoute.SearchMap.route) {
                    popUpTo(PolicePhoneRoute.AuthBootstrap.route) {
                        inclusive = true
                    }
                    launchSingleTop = true
                }
            }

            OfflineStartupState.RequiresConnection, null -> Unit
        }
    }

    val incidentEntered = incidentSessionState.entered || BuildConfig.SURI_MAP_DEBUG_MAP_ONLY
    val resumingSearch =
        pendingRecoveredSearch != null &&
            pendingRecoveredSearch?.incidentContext?.incidentId == incidentSessionState.incidentContext?.incidentId

    LaunchedEffect(pendingRecoveredSearch, incidentEntered, incidentSessionState.incidentContext) {
        val recovered = pendingRecoveredSearch ?: return@LaunchedEffect
        val enteredContext =
            incidentSessionState.incidentContext
                ?.takeIf { incidentEntered && it.incidentId == recovered.incidentContext.incidentId }
                ?: return@LaunchedEffect
        // 이어 갈 수색의 수색 차수로 기록한다. 서버의 수색 차수와 다르면 아래 재검증에서 수색을 정리하고 새 수색 차수로 넘어간다.
        val recoveredContext = enteredContext.copy(currentOpId = recovered.incidentContext.currentOpId)
        if (recoveredContext != enteredContext) {
            incidentSessionState.activateIncidentContext(recoveredContext)
            return@LaunchedEffect
        }
        recordingSession = recovered.recordingSession
        pendingRecoveredSearch = null
    }

    LaunchedEffect(
        application,
        context,
        offlineStartupState,
        offlineStartupHandled,
        searchRecordingContext,
        searchRecordingApiBaseUrl,
        shouldCollectRecordingGps,
        activeRecordingSearchPathId,
        incidentEntered,
        pendingRecoveredSearch
    ) {
        if (!canUpdateSearchPathLocationService(offlineStartupState, offlineStartupHandled)) {
            return@LaunchedEffect
        }
        val action =
            searchPathLocationServiceAction(
                entered = incidentEntered,
                recoveryPending = resumingSearch,
                recording = shouldCollectRecordingGps && activeRecordingSearchPathId != null
            )
        when (action) {
            SearchPathLocationServiceAction.Leave -> Unit
            SearchPathLocationServiceAction.Stop -> {
                application.stopSearchPathLocationRecording()
                SearchPathLocationService.stop(context)
            }
            SearchPathLocationServiceAction.Start ->
                SearchPathLocationService.start(
                    context = context,
                    writeContext = searchRecordingContext.toSearchPathWriteContext(),
                    searchPathId = checkNotNull(activeRecordingSearchPathId),
                    apiBaseUrl = searchRecordingApiBaseUrl
                )
        }
    }

    val searchDuty = rememberSearchDutyCoordinator(incidentSessionState.policePhoneContext, clockSyncState)
    LaunchedEffect(searchDuty, incidentSessionState.incidentContext) {
        val incidentContext =
            incidentSessionState.incidentContext
                ?.takeIf { it.onDuty && it.currentDutyShiftId == null }
                ?: return@LaunchedEffect
        while (true) {
            val duty = searchDuty.savedDuty(incidentContext, incidentSessionState.policePhoneContext?.accountId)
            if (duty != null) {
                incidentSessionState.startDuty(duty)
                return@LaunchedEffect
            }
            delay(SEARCH_MAP_SERVER_REFRESH_MS)
        }
    }

    LaunchedEffect(currentRoute) {
        if (currentRoute == PolicePhoneRoute.IncidentList || currentRoute == PolicePhoneRoute.AuthBootstrap) {
            incidentSessionState.closeIncidentScreens()
        }
    }

    OfflinePackageVersionEffect(
        enabled = incidentSessionState.entered,
        incidentSessionState = incidentSessionState,
        clockSyncState = clockSyncState,
        onOperationalPeriodChanged = moveToOperationalPeriod
    )

    LaunchedEffect(
        offlineStartupState,
        offlineStartupHandled,
        offlineSearchRecoveryRevalidator,
        startupAccountId,
        incidentSessionState.incidentContext?.incidentId,
        incidentSessionState.incidentContext?.currentOpId
    ) {
        val recovered = offlineStartupState as? OfflineStartupState.SearchMap
            ?: return@LaunchedEffect
        if (!offlineStartupHandled) {
            return@LaunchedEffect
        }
        val accountId = startupAccountId?.takeIf(String::isNotBlank)
            ?: return@LaunchedEffect
        val incidentId = recovered.incidentContext.incidentId
        val opId = recovered.incidentContext.currentOpId?.takeIf(String::isNotBlank)
            ?: return@LaunchedEffect
        // 들어가지 못한 동안 다른 사건을 골랐으면 그 사건의 화면을 닫지 않는다.
        val selected = incidentSessionState.incidentContext
        if (recoveredSearchValidated || selected?.incidentId != incidentId || selected.currentOpId != opId) {
            return@LaunchedEffect
        }

        while (true) {
            when (val result = offlineSearchRecoveryRevalidator.validate(incidentId, opId)) {
                OfflineSearchRevalidationResult.Valid -> {
                    recoveredSearchValidated = true
                    return@LaunchedEffect
                }
                OfflineSearchRevalidationResult.Retry -> delay(SEARCH_MAP_SERVER_REFRESH_MS)
                is OfflineSearchRevalidationResult.Invalid -> {
                    // 앱을 꺼 둔 동안 수색 차수가 바뀌었으면 사건 목록으로 보내지 않고 새 수색 차수로 넘어간다.
                    if (result.reason == OfflineSearchInvalidReason.OperationalPeriodChanged) {
                        recoveredSearchValidated = true
                        moveToOperationalPeriod(incidentId, null)
                        return@LaunchedEffect
                    }
                    withContext(NonCancellable) {
                        searchPathLocationRecorder.stop()
                        offlineStartupStateLoader.clearRecoveredSearch(accountId, incidentId)
                    }
                    recordingSession = SearchRecordingSessionState()
                    pendingRecoveredSearch = null
                    incidentSessionState.clearIncidentContext()
                    offlineStartupState = OfflineStartupState.IncidentList
                    navController.navigateToIncidentListRoot()
                    return@LaunchedEffect
                }
            }
        }
    }

    LaunchedEffect(incidentSessionState.incidentContext, incidentSessionState.policePhoneContext) {
        sessionSnapshotStore.save(
            incidentContext = incidentSessionState.incidentContext,
            policePhoneContext = incidentSessionState.policePhoneContext
        )
    }

    LaunchedEffect(currentRoute) {
        if (PolicePhoneBottomNavigation.selectedRouteFor(currentRoute) == null) {
            showIncidentExitConfirm = false
        }
    }

    var loginNotice by remember { mutableStateOf<String?>(null) }
    val expireSession: (String?) -> Unit = { notice ->
        loginNotice = notice
        incidentSessionState.policePhoneContext?.let { expiredContext ->
            startFcmLogoutCleanup(
                application = application,
                apiBaseUrl = expiredContext.apiBaseUrl,
                policePhoneId = expiredContext.policePhoneId,
                accessToken = { expiredContext.accessToken }
            )
        }
        accountSessions.screenSessionRejected()
        oidcAuthStateJson = null
        incidentSessionState.clearOidcSession()
        navController.navigateToAuthBootstrapRoot()
    }
    OidcSessionRefreshEffect(
        enabled =
        offlineStartupState != null &&
            offlineStartupState != OfflineStartupState.RequiresConnection,
        policePhoneContext = incidentSessionState.policePhoneContext,
        authStateJson = oidcAuthStateJson,
        onSessionRefreshed = { previousAuthStateJson, oidcSession ->
            val sessionToUse =
                accountSessions.screenSessionRefreshed(previousAuthStateJson, oidcSession.authStateJson)
                    ?.let(AndroidOidcLoginClient::sessionFromAuthStateJson)
            if (sessionToUse != null) {
                oidcAuthStateJson = sessionToUse.authStateJson
                incidentSessionState.policePhoneContext
                    ?.withOidcSession(sessionToUse)
                    ?.let(incidentSessionState::activatePolicePhoneContext)
            }
        },
        onSessionExpired = { expireSession(null) }
    )
    LaunchedEffect(application) {
        // 앱을 켤 때 지난번에 보내지 못한 철회를 다시 요청한다.
        OfflineTokenRevocationWorker.schedule(application)
    }
    IncidentAssignmentRefreshEffect(onRefresh = { assignmentRefreshNonce += 1 })
    MarkerAlertEffect(onAlert = { markerAlert = it })
    IncidentClosedEffect(
        policePhoneContext = incidentSessionState.policePhoneContext,
        currentIncidentId = incidentSessionState.incidentContext?.incidentId,
        onClosed = { incidentClosed = it }
    )
    OperationalPeriodTransitionedEffect(onTransitioned = moveByTransitionMessage)
    NotificationPermissionEffect()
    Surface(modifier = Modifier.fillMaxSize(), color = PoliBgBase) {
        AppOverlayHost(
            state =
            AppOverlayState(
                incidentClosed = incidentClosed,
                blockedQueue = blockedQueue,
                handoverMemoSaved = handoverMemoSaved,
                searchPathEnded = searchPathEnded,
                markerAlert = markerAlert,
                operationalPeriodTransitioned = operationalPeriodTransitioned
            ),
            onDismissOperationalPeriodTransitioned = { operationalPeriodTransitioned = false },
            onDismissIncidentClosed = {
                incidentClosed = null
                incidentSessionState.clearIncidentContext()
                navController.navigateToIncidentListRoot()
            },
            onOpenBlockedQueue = {
                blockedQueue = null
                navController.navigateToIncidentTopLevel(PolicePhoneRoute.BlockedOutbox)
            },
            onDismissHandoverMemoSaved = { handoverMemoSaved = null },
            onDismissSearchPathEnded = { searchPathEnded = null },
            onDismissMarkerAlert = { markerAlert = null },
            onOpenMarkerAlert = { markerId ->
                markerAlert = null
                navController.navigateToSingleTop(SearchMapDeepLink.markerFocusRoute(markerId))
            }
        ) {
            FcmRegistrationEffect(policePhoneContext = incidentSessionState.policePhoneContext)
            AccountHeartbeatEffect(
                scheduler = application.accountHeartbeatScheduler,
                policePhoneContext = incidentSessionState.policePhoneContext
            )
            // 어떤 경로로 사건 화면을 열어도 여기에서 타일을 다 받았는지 확인한다.
            val incidentScreen: @Composable (content: @Composable () -> Unit) -> Unit = { content ->
                IncidentEntryGuard(
                    incidentSessionState = incidentSessionState,
                    navController = navController,
                    clockSyncState = clockSyncState,
                    moveToOperationalPeriod = moveToOperationalPeriod,
                    onReadyVersionFound = searchMapViewHandle::prepare,
                    content = content
                )
            }
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = PoliBgBase,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (showIncidentBottomNavigation) {
                        IncidentBottomNavigationBar(
                            items = PolicePhoneBottomNavigation.items,
                            selectedRoute = selectedBottomNavigationRoute,
                            onSelect = { route ->
                                if (currentRoute != route) {
                                    navController.navigateToIncidentTopLevel(route)
                                }
                            }
                        )
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = debugStartDestination(),
                    modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    composable(PolicePhoneRoute.AuthBootstrap.route) {
                        AuthBootstrapRoute(
                            onlineCheckEnabled = offlineStartupState == OfflineStartupState.RequiresConnection,
                            incidentSessionState = incidentSessionState,
                            navController = navController,
                            assignmentRefreshNonce = assignmentRefreshNonce,
                            initialOidcSession = persistedOidcSession,
                            loginNotice = loginNotice,
                            onLoggedIn = { oidcSession ->
                                loginNotice = null
                                accountSessions.loggedIn(oidcSession.authStateJson)
                                oidcAuthStateJson = oidcSession.authStateJson
                            },
                            onSessionRefreshed = { previousAuthStateJson, oidcSession ->
                                accountSessions.screenSessionRefreshed(previousAuthStateJson, oidcSession.authStateJson)
                                    ?.let { oidcAuthStateJson = it }
                            },
                            onSessionRejected = {
                                accountSessions.screenSessionRejected()
                                oidcAuthStateJson = null
                            },
                            logOutAccount = logOutAccount,
                            pendingKeycloakLogout = pendingKeycloakLogout,
                            onKeycloakLogoutStarted = { pendingKeycloakLogout = null }
                        )
                    }
                    composable(PolicePhoneRoute.IncidentList.route) {
                        IncidentListRoute(
                            incidentSessionState = incidentSessionState,
                            navController = navController,
                            incidentClosed = incidentClosed,
                            clockSyncState = clockSyncState,
                            assignmentRefreshNonce = assignmentRefreshNonce,
                            onClearClosedOverlay = { incidentClosed = null },
                            onLogout = {
                                pendingKeycloakLogout = logOutAccount()
                                navController.navigateToAuthBootstrapRoot()
                            }
                        )
                    }
                    composable(PolicePhoneRoute.IncidentHome.route) {
                        incidentScreen {
                            IncidentHomeRoute(
                                incidentSessionState = incidentSessionState,
                                navController = navController
                            )
                        }
                    }
                    composable(PolicePhoneRoute.OfflinePackage.route) {
                        OfflinePackageRoute(
                            incidentSessionState = incidentSessionState,
                            navController = navController,
                            clockSyncState = clockSyncState
                        )
                    }
                    composable(
                        route = SearchMapDeepLink.RoutePattern,
                        arguments =
                        listOf(
                            navArgument(SearchMapDeepLink.FOCUS_MARKER_ID_ARG) {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            }
                        )
                    ) { backStackEntry ->
                        val screensOpen = incidentSessionState.screensOpen || BuildConfig.SURI_MAP_DEBUG_MAP_ONLY
                        val preparingMap =
                            searchMapViewHandle.preparationAllowed && currentBackStackEntry?.id == backStackEntry.id
                        val rememberedSearchMapState =
                            incidentSessionState.incidentContext
                                ?.incidentId
                                ?.let(searchMapStateByIncident::get)
                        val preparedForIncident =
                            preparedSearchMapState
                                ?.takeIf { (key, _) ->
                                    key ==
                                        (
                                            incidentSessionState.incidentContext?.incidentId to
                                                incidentSessionState.incidentContext?.currentOpId
                                            )
                                }
                                ?.second
                        val cachedSearchMapState = rememberedSearchMapState ?: preparedForIncident
                        Box(modifier = Modifier.fillMaxSize().background(PoliBgInput)) {
                            // 화면이 열리기 전에는 incidentScreen의 확인 화면에 가려진다.
                            if (screensOpen || preparingMap) {
                                MapLibreMapHost(
                                    mapViewHandle = searchMapViewHandle,
                                    preparedState =
                                    incidentSessionState.policePhoneContext
                                        .toMapLibreRuntimeMapState()
                                        .withPreparedViewport(preparedForIncident),
                                    // 수색 차수가 바뀌면 이전 수색 차수의 도형을 화면이 열리기 전에 지운다.
                                    keepDrawnOverlays = rememberedSearchMapState != null
                                )
                            }
                            incidentScreen {
                                SearchMapRoute(
                                    incidentSessionState = incidentSessionState,
                                    navController = navController,
                                    focusMarkerId =
                                    backStackEntry.arguments?.getString(SearchMapDeepLink.FOCUS_MARKER_ID_ARG),
                                    clockSyncState = clockSyncState,
                                    mapViewHandle = searchMapViewHandle,
                                    recordingSession = recordingSession,
                                    onRecordingSessionChanged = { recordingSession = it },
                                    searchDuty = searchDuty,
                                    searchPathRecorder = searchPathRecorder,
                                    searchPathLocationRecorder = searchPathLocationRecorder,
                                    locationUpdates = searchPathLocationUpdates,
                                    recordingLocationFix = latestRecordingLocationFix,
                                    cachedSearchMapState = cachedSearchMapState,
                                    restoredViewportBounds =
                                    incidentSessionState.incidentContext
                                        ?.incidentId
                                        ?.let(searchMapViewportByIncident::get),
                                    onSearchMapStateChanged = { incidentId, state ->
                                        searchMapStateByIncident = searchMapStateByIncident + (incidentId to state)
                                    },
                                    onViewportBoundsChanged = { incidentId, bounds ->
                                        searchMapViewportByIncident =
                                            searchMapViewportByIncident + (incidentId to bounds)
                                    },
                                    onOpenBlockedOutbox = {
                                        navController.navigateToIncidentTopLevel(PolicePhoneRoute.BlockedOutbox)
                                    },
                                    onRequestIncidentExit = {
                                        showIncidentExitConfirm = true
                                    },
                                    onSearchPathEnded = { pendingSync ->
                                        searchPathEnded = SearchPathEndedToastState(pendingSync = pendingSync)
                                    }
                                )
                            }
                        }
                    }
                    composable(PolicePhoneRoute.HandoverSummary.route) {
                        incidentScreen {
                            HandoverSummaryRoute(
                                incidentSessionState = incidentSessionState,
                                navController = navController,
                                clockSyncState = clockSyncState,
                                searchDuty = searchDuty,
                                onDutyEnded = onDutyEnded,
                                mode = DutyHandoverScreenMode.HandoverFinalize
                            )
                        }
                    }
                    composable(PolicePhoneRoute.WorkStatus.route) {
                        incidentScreen {
                            HandoverSummaryRoute(
                                incidentSessionState = incidentSessionState,
                                navController = navController,
                                clockSyncState = clockSyncState,
                                searchDuty = searchDuty,
                                onDutyEnded = onDutyEnded,
                                mode = DutyHandoverScreenMode.WorkStatus
                            )
                        }
                    }
                    composable(PolicePhoneRoute.HandoverMemo.route) {
                        incidentScreen {
                            HandoverMemoRoute(
                                incidentSessionState = incidentSessionState,
                                navController = navController,
                                clockSyncState = clockSyncState,
                                onMemoSaved = { pendingSync ->
                                    handoverMemoSaved = HandoverMemoSavedToastState(pendingSync = pendingSync)
                                }
                            )
                        }
                    }
                    composable(PolicePhoneRoute.MarkerDetail.route) {
                        incidentScreen {
                            MarkerDetailRoute(
                                incidentSessionState = incidentSessionState,
                                navController = navController,
                                markerId = null,
                                clockSyncState = clockSyncState
                            )
                        }
                    }
                    composable(
                        route = MarkerDetailDeepLink.RoutePattern,
                        arguments =
                        listOf(
                            navArgument(MarkerDetailDeepLink.MARKER_ID_ARG) {
                                type = NavType.StringType
                            }
                        )
                    ) { backStackEntry ->
                        incidentScreen {
                            MarkerDetailRoute(
                                incidentSessionState = incidentSessionState,
                                navController = navController,
                                markerId = backStackEntry.arguments?.getString(MarkerDetailDeepLink.MARKER_ID_ARG),
                                clockSyncState = clockSyncState
                            )
                        }
                    }
                    composable(PolicePhoneRoute.BlockedOutbox.route) {
                        incidentScreen {
                            BlockedOutboxRoute(
                                incidentSessionState = incidentSessionState,
                                navController = navController,
                                clockSyncState = clockSyncState,
                                onSessionExpired = { expireSession(BlockedOutboxRetryNotice.LoginRequired.message) }
                            )
                        }
                    }
                }
            }
            PolicePhoneBackPolicyHandler(
                currentRoute = currentRoute,
                incidentScreensOpen = incidentSessionState.screensOpen,
                navController = navController,
                onIncidentSupportTabBack = { navController.navigateToIncidentTopLevel(PolicePhoneRoute.SearchMap) }
            )
            if (showIncidentExitConfirm) {
                ConfirmLeaveDialog(
                    title = "사건 선택으로 이동할까요?",
                    body = "현재 사건의 수색 기록 상태는 유지됩니다. 다른 사건을 선택해야 할 때만 이동하세요.",
                    dismissText = "계속 보기",
                    confirmText = "사건 선택",
                    confirmVariant = PoliButtonVariant.Primary,
                    onDismiss = { showIncidentExitConfirm = false },
                    onConfirm = {
                        showIncidentExitConfirm = false
                        navController.navigateToIncidentListRoot()
                    }
                )
            }
        }
    }
}

private fun accountSessionLifecycle(
    application: SuriMapApplication,
    screenSessions: OidcSessionStateStore
): AccountSessionLifecycle {
    val outboxDao = SuriMapDatabaseProvider.database(application).outboxDao()
    val replayScheduler = OutboxReplayScheduler(WorkManager.getInstance(application))
    return AccountSessionLifecycle(
        screenSessions = screenSessions,
        offlineTokens = OfflineTokenStore(application),
        scheduleReplay = { accountId ->
            val apiBaseUrl = AndroidManagedConfigurationReader(context = application).read().apiBaseUrl
            application.accountSessionScope.launch {
                outboxDao.findReplayTargetsByAuthor(accountId).forEach { target ->
                    replayScheduler.schedule(
                        OutboxReplayWorkRequest(
                            incidentId = target.incidentId,
                            policePhoneId = target.policePhoneId,
                            apiBaseUrl = apiBaseUrl
                        )
                    )
                }
            }
        },
        scheduleRevocation = { OfflineTokenRevocationWorker.schedule(application) }
    )
}

private val IncidentEntryProcessToken = UUID.randomUUID().toString()

private val IncidentEntryStateSaver =
    listSaver<IncidentEntryState, String>(
        save = { it.save(IncidentEntryProcessToken) },
        restore = { IncidentEntryState.restore(it, IncidentEntryProcessToken) }
    )

@Composable
private fun IncidentEntryGuard(
    incidentSessionState: IncidentSessionState,
    navController: NavHostController,
    clockSyncState: ClockSyncState,
    moveToOperationalPeriod: suspend (String, String?) -> Unit,
    onReadyVersionFound: () -> Unit,
    content: @Composable () -> Unit
) {
    if (incidentSessionState.screensOpen || BuildConfig.SURI_MAP_DEBUG_MAP_ONLY) {
        content()
        return
    }
    val incidentId = incidentSessionState.incidentContext?.incidentId
    val policePhoneContext = incidentSessionState.policePhoneContext
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycle = lifecycleOwner.lifecycle
    val coordinator by rememberUpdatedState(
        rememberIncidentEntryCoordinator(policePhoneContext, clockSyncState, onReadyVersionFound)
    )

    // 확인하는 동안 수색 차수가 바뀌면 이전 수색 차수로 들어가지 않도록 처음부터 다시 확인한다.
    LaunchedEffect(incidentId, incidentSessionState.incidentContext?.currentOpId, policePhoneContext?.policePhoneId) {
        // 새로 여는 화면에서는 이동 애니메이션이 끝나기를 기다리지 않고 확인을 시작한다.
        // 다른 화면으로 옮겨 가면서 사라지는 화면에서는 들어가기를 시작하지 않는다.
        if (navController.currentBackStackEntry !== lifecycleOwner) {
            lifecycle.withResumed {}
        }
        val incidentContext = incidentSessionState.incidentContext
        if (incidentContext == null || policePhoneContext == null) {
            navController.navigateToIncidentListRoot()
            return@LaunchedEffect
        }
        val result =
            coordinator.enter(incidentContext) { enteredContext ->
                // 확인하는 동안 사용자가 나갔으면 이 화면은 다시 RESUMED가 되지 않고 사라진다.
                while (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    lifecycle.withResumed {}
                }
                incidentSessionState.enterIncident(enteredContext)
            }
        when (result) {
            IncidentEntryResult.TilesRequired ->
                lifecycle.withResumed { navController.navigateToOfflinePackagePreparation() }
            // 새 수색 차수로 넘어가면 이 확인이 새 수색 차수로 다시 시작된다.
            is IncidentEntryResult.OperationalPeriodChanged ->
                moveToOperationalPeriod(result.context.incidentId, result.context.currentOpId)
            is IncidentEntryResult.Entered -> Unit
        }
    }
    BackHandler { navController.navigateToIncidentListRoot() }
    // 아래에서 미리 준비하는 지도가 보이거나 눌리지 않도록 불투명한 Surface로 가린다.
    Surface(modifier = Modifier.fillMaxSize(), color = PoliBgBase) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = "지도 데이터를 확인하고 있습니다.", style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun rememberIncidentEntryCoordinator(
    policePhoneContext: PolicePhoneContext?,
    clockSyncState: ClockSyncState,
    onReadyVersionFound: () -> Unit
): IncidentEntryCoordinator {
    val context = LocalContext.current.applicationContext
    // 앱을 다시 켜면 저장된 access token이 만료됐을 수 있으므로 갱신한 토큰으로 확인한다.
    val accessTokenProvider = remember(context) { EntryCheckAccessTokenProvider(context) }
    val searchDuty = rememberSearchDutyCoordinator(policePhoneContext, clockSyncState)
    return remember(context, policePhoneContext, searchDuty, onReadyVersionFound) {
        val database = SuriMapDatabaseProvider.database(context)
        val policePhoneId = policePhoneContext?.policePhoneId.orEmpty()
        val apiBaseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL
        val packageRepository =
            OfflinePackageRepository(
                apiClient = slowManifestApiClient(apiBaseUrl),
                accessTokenProvider = accessTokenProvider
            )
        IncidentEntryCoordinator(
            readyManifestVersion = { incidentId ->
                database.offlinePackageInstallationDao().find(incidentId, policePhoneId)?.readyManifestVersion
            },
            // 토큰을 갱신하는 동안 화면이 멈추지 않도록 main thread 밖에서 요청한다.
            manifest = { incidentId ->
                withContext(Dispatchers.IO) {
                    packageRepository.manifest(OfflinePackageManifestQuery(incidentId, policePhoneId))
                }
            },
            // main thread가 막혀 있어도 업무폰 DB 확인과 서버 요청이 늦어지지 않도록 처음부터 main thread 밖에서 한다.
            resolveContext = { incidentContext ->
                withContext(Dispatchers.IO) { searchDuty.resolve(incidentContext, policePhoneContext?.accountId) }
            },
            onReadyVersionFound = onReadyVersionFound
        )
    }
}

@Composable
private fun rememberSearchDutyCoordinator(
    policePhoneContext: PolicePhoneContext?,
    clockSyncState: ClockSyncState
): SearchDutyCoordinator {
    val application = LocalContext.current.applicationContext as SuriMapApplication
    val accessTokenProvider = remember(application) { EntryCheckAccessTokenProvider(application) }
    val contextResolver = rememberIncidentSessionContextResolver(policePhoneContext, accessTokenProvider)
    return remember(application, policePhoneContext, clockSyncState, contextResolver) {
        val database = SuriMapDatabaseProvider.database(application)
        SearchDutyCoordinator(
            activeDuties = ActiveDutyStore(application),
            outboxDao = database.outboxDao(),
            searchRecordingStateDao = database.searchRecordingStateDao(),
            dutyShiftRecorder =
            DutyShiftLocalRecorder(
                syncClient =
                SchedulingSyncClient(
                    delegate = RoomSyncClient(database),
                    scheduleReplay = OutboxReplayScheduler(WorkManager.getInstance(application))::schedule,
                    apiBaseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL
                ),
                clockOffsetMs = clockSyncState::clockOffsetMs,
                clockSyncedAt = clockSyncState::clockSyncedAt
            ),
            searchPathRecorder = application.searchPathRecorder,
            stopLocationRecording = application::stopSearchPathLocationRecording,
            // 토큰을 갱신하는 동안 화면이 멈추지 않도록 main thread 밖에서 요청한다.
            resolveContext = { incidentContext ->
                withContext(Dispatchers.IO) {
                    contextResolver.resolve(
                        currentContext = incidentContext,
                        policePhoneId = policePhoneContext?.policePhoneId,
                        accountId = policePhoneContext?.accountId
                    )
                }
            }
        )
    }
}

@Composable
private fun rememberIncidentSessionContextResolver(
    policePhoneContext: PolicePhoneContext?,
    accessTokenProvider: AccessTokenProvider = policePhoneContext.accessTokenProvider()
): IncidentSessionContextResolver = remember(policePhoneContext?.apiBaseUrl, policePhoneContext?.accessToken) {
    val apiClient =
        SuriMapApiClient(baseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL)
    IncidentSessionContextResolver(
        operationalPeriods =
        OperationalPeriodReadRepository(
            apiClient = apiClient,
            accessTokenProvider = accessTokenProvider
        )::list,
        dutyShifts =
        DutyShiftRepository(
            apiClient = apiClient,
            accessTokenProvider = accessTokenProvider
        )::listDutyShifts
    )
}

// 사건 화면을 쓰는 동안 새 버전이 나오면 화면을 막지 않고 백그라운드에서 받는다.
// 같은 조회로 서버의 현재 수색 차수도 확인한다. FCM을 받지 못해도 통신이 되면 1분 안에 새 수색 차수로 넘어간다.
@Composable
private fun OfflinePackageVersionEffect(
    enabled: Boolean,
    incidentSessionState: IncidentSessionState,
    clockSyncState: ClockSyncState,
    onOperationalPeriodChanged: suspend (incidentId: String, opId: String) -> Unit
) {
    val context = LocalContext.current.applicationContext
    val incidentContext = incidentSessionState.incidentContext
    val policePhoneContext = incidentSessionState.policePhoneContext
    LaunchedEffect(
        enabled,
        incidentContext?.incidentId,
        incidentContext?.currentOpId,
        policePhoneContext?.policePhoneId,
        policePhoneContext?.apiBaseUrl,
        policePhoneContext?.accessToken
    ) {
        if (!enabled || incidentContext == null || policePhoneContext == null) {
            return@LaunchedEffect
        }
        val incidentId = incidentContext.incidentId
        val policePhoneId = policePhoneContext.policePhoneId
        val apiClient = SuriMapApiClient(baseUrl = policePhoneContext.apiBaseUrl)
        val accessTokenProvider = policePhoneContext.accessTokenProvider()
        val installationDao = SuriMapDatabaseProvider.database(context).offlinePackageInstallationDao()
        val scheduler = OfflinePackageDownloadScheduler(WorkManager.getInstance(context))
        val watcher =
            OfflinePackageVersionWatcher(
                readyManifestVersion = { installationDao.find(incidentId, policePhoneId)?.readyManifestVersion },
                mapRevisions = {
                    SearchMapRevisionRepository(apiClient, accessTokenProvider)
                        .revisions(SearchMapRevisionQuery(incidentId, incidentContext.currentOpId, policePhoneId))
                        .also { response ->
                            response.changedCurrentOpIdOrNull(incidentContext.currentOpId)
                                ?.let { opId -> onOperationalPeriodChanged(incidentId, opId) }
                        }
                },
                manifest = {
                    OfflinePackageRepository(
                        apiClient = slowManifestApiClient(policePhoneContext.apiBaseUrl),
                        accessTokenProvider = accessTokenProvider
                    ).manifest(OfflinePackageManifestQuery(incidentId, policePhoneId))
                },
                scheduleDownload = {
                    scheduler.schedule(
                        offlinePackageDownloadRequest(incidentId, policePhoneContext, clockSyncState)
                    )
                }
            )
        // 연결이 끊긴 동안 놓친 전환을 다음 60초 확인까지 기다리지 않고 바로 확인한다.
        launch {
            merge(context.connectionRestored(), (context as SuriMapApplication).fcmMessagesDeleted)
                .collect { watcher.check() }
        }
        while (true) {
            watcher.check()
            delay(OFFLINE_PACKAGE_VERSION_CHECK_MS)
        }
    }
}

private fun offlinePackageDownloadRequest(
    incidentId: String,
    policePhoneContext: PolicePhoneContext,
    clockSyncState: ClockSyncState
): OfflinePackageDownloadWorkRequest {
    val clockSnapshot = clockSyncState.snapshot()
    return OfflinePackageDownloadWorkRequest(
        incidentId = incidentId,
        policePhoneId = policePhoneContext.policePhoneId,
        apiBaseUrl = policePhoneContext.apiBaseUrl,
        clockOffsetMs = clockSnapshot.clockOffsetMs,
        clockSyncedAt = clockSnapshot.clockSyncedAt?.toString()
    )
}

// 사건에 들어가지 못해 준비 화면에 있어도, 수색 지도에서와 같은 조건으로 미전송 기록의 전송을 예약한다.
// 화면의 미전송 건수에는 로그인한 계정이 작성한 기록만 들어가므로, 재전송 예약에는 작성 계정과 관계없이 센 건수를 쓴다.
@Composable
private fun UnsentOutboxReplayEffect(
    incidentId: String?,
    policePhoneId: String?,
    apiBaseUrl: String,
    outboxDao: OutboxDao,
    scheduleReplay: (OutboxReplayWorkRequest) -> Unit
) {
    val readyIncidentId = incidentId?.takeIf(String::isNotBlank)
    val readyPolicePhoneId = policePhoneId?.takeIf(String::isNotBlank)
    val outboxReplayRowCount by remember(readyIncidentId, readyPolicePhoneId, outboxDao) {
        if (readyIncidentId == null || readyPolicePhoneId == null) {
            flowOf(0)
        } else {
            outboxDao.observeReplayRowCount(readyIncidentId, readyPolicePhoneId)
        }
    }.collectAsState(initial = 0)
    LaunchedEffect(readyIncidentId, readyPolicePhoneId, apiBaseUrl, outboxReplayRowCount) {
        if (readyIncidentId != null && readyPolicePhoneId != null && outboxReplayRowCount > 0) {
            scheduleReplay(
                OutboxReplayWorkRequest(
                    incidentId = readyIncidentId,
                    policePhoneId = readyPolicePhoneId,
                    apiBaseUrl = apiBaseUrl
                )
            )
        }
    }
}

@Composable
private fun PolicePhoneBackPolicyHandler(
    currentRoute: PolicePhoneRoute?,
    incidentScreensOpen: Boolean,
    navController: NavHostController,
    onIncidentSupportTabBack: () -> Unit
) {
    val context = LocalContext.current
    val handledByRoute = currentRoute == PolicePhoneRoute.SearchMap || currentRoute == PolicePhoneRoute.HandoverMemo
    BackHandler(
        enabled = currentRoute != null &&
            currentRoute != PolicePhoneRoute.AuthBootstrap &&
            !handledByRoute
    ) {
        val parentRoute = PolicePhoneBackNavigation.parentRouteFor(currentRoute, incidentScreensOpen)
        when {
            currentRoute == PolicePhoneRoute.IncidentHome ||
                currentRoute == PolicePhoneRoute.WorkStatus ||
                currentRoute == PolicePhoneRoute.HandoverSummary ||
                currentRoute == PolicePhoneRoute.BlockedOutbox -> onIncidentSupportTabBack()
            parentRoute == PolicePhoneRoute.IncidentList -> navController.navigateToIncidentListRoot()
            parentRoute != null -> navController.navigateBackToParentRoute(parentRoute)
            currentRoute == PolicePhoneRoute.IncidentList -> context.findActivity()?.finish()
            else -> Unit
        }
    }
}

@Composable
private fun ConfirmLeaveDialog(
    title: String,
    body: String,
    confirmText: String,
    dismissText: String = "계속 작성",
    confirmVariant: PoliButtonVariant = PoliButtonVariant.Danger,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        PoliCard(strong = true) {
            Column(verticalArrangement = Arrangement.spacedBy(PoliDimens.Space4)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(text = body, style = MaterialTheme.typography.bodyMedium, color = PoliFgMuted)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PoliDimens.Space3)
                ) {
                    PoliButton(
                        text = dismissText,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        variant = PoliButtonVariant.Secondary
                    )
                    PoliButton(
                        text = confirmText,
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f),
                        variant = confirmVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun IncidentBottomNavigationBar(
    items: List<PolicePhoneBottomNavItem>,
    selectedRoute: PolicePhoneRoute?,
    onSelect: (PolicePhoneRoute) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = PoliBgSurface,
        contentColor = PoliPrimaryFg,
        border = BorderStroke(1.dp, PoliBorder)
    ) {
        NavigationBar(
            modifier = Modifier.fillMaxWidth(),
            containerColor = PoliBgSurface,
            contentColor = PoliPrimaryFg,
            tonalElevation = 0.dp
        ) {
            items.forEach { item ->
                val selected = item.route == selectedRoute
                NavigationBarItem(
                    modifier = Modifier.semantics { contentDescription = item.contentDescription },
                    selected = selected,
                    onClick = { onSelect(item.route) },
                    icon = {
                        IncidentBottomNavigationIcon(
                            route = item.route,
                            selected = selected,
                            modifier = Modifier.size(PoliDimens.TouchMin / 2)
                        )
                    },
                    label = {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    },
                    colors =
                    NavigationBarItemDefaults.colors(
                        selectedIconColor = PoliPrimaryFg,
                        selectedTextColor = PoliPrimaryFg,
                        indicatorColor = PoliPrimaryFillSoft,
                        unselectedIconColor = PoliFgMuted,
                        unselectedTextColor = PoliFgMuted
                    )
                )
            }
        }
    }
}

@Composable
private fun IncidentBottomNavigationIcon(route: PolicePhoneRoute, selected: Boolean, modifier: Modifier = Modifier) {
    val color = if (selected) PoliPrimaryFg else PoliFgMuted
    Canvas(modifier = modifier) {
        val side = size.minDimension
        val stroke = Stroke(width = side * 0.085f, cap = StrokeCap.Round)
        fun offset(x: Float, y: Float): Offset = Offset(side * x, side * y)
        fun line(startX: Float, startY: Float, endX: Float, endY: Float) {
            drawLine(
                color = color,
                start = offset(startX, startY),
                end = offset(endX, endY),
                strokeWidth = stroke.width,
                cap = StrokeCap.Round
            )
        }

        when (route) {
            PolicePhoneRoute.IncidentHome,
            PolicePhoneRoute.OfflinePackage -> {
                val topLeft = Offset(side * 0.24f, side * 0.17f)
                val iconSize = Size(side * 0.52f, side * 0.66f)
                drawRoundRect(
                    color = color,
                    topLeft = topLeft,
                    size = iconSize,
                    cornerRadius = CornerRadius(side * 0.08f, side * 0.08f),
                    style = stroke
                )
                line(0.36f, 0.39f, 0.64f, 0.39f)
                line(0.36f, 0.55f, 0.58f, 0.55f)
            }
            PolicePhoneRoute.SearchMap -> {
                drawCircle(
                    color = color,
                    radius = side * 0.18f,
                    center = offset(0.50f, 0.36f),
                    style = stroke
                )
                drawCircle(color = color, radius = side * 0.055f, center = offset(0.50f, 0.36f))
                line(0.50f, 0.54f, 0.50f, 0.82f)
                line(0.32f, 0.82f, 0.68f, 0.82f)
            }
            PolicePhoneRoute.HandoverSummary -> {
                line(0.23f, 0.36f, 0.72f, 0.36f)
                line(0.58f, 0.22f, 0.72f, 0.36f)
                line(0.58f, 0.50f, 0.72f, 0.36f)
                line(0.77f, 0.64f, 0.28f, 0.64f)
                line(0.42f, 0.50f, 0.28f, 0.64f)
                line(0.42f, 0.78f, 0.28f, 0.64f)
            }
            PolicePhoneRoute.BlockedOutbox -> {
                val topLeft = Offset(side * 0.18f, side * 0.31f)
                val iconSize = Size(side * 0.64f, side * 0.45f)
                drawRoundRect(
                    color = color,
                    topLeft = topLeft,
                    size = iconSize,
                    cornerRadius = CornerRadius(side * 0.08f, side * 0.08f),
                    style = stroke
                )
                line(0.29f, 0.31f, 0.39f, 0.16f)
                line(0.61f, 0.16f, 0.71f, 0.31f)
                line(0.36f, 0.58f, 0.64f, 0.58f)
            }
            else -> {
                drawCircle(color = color, radius = side * 0.28f, center = offset(0.5f, 0.5f), style = stroke)
            }
        }
    }
}

@Composable
private fun OidcSessionRefreshEffect(
    enabled: Boolean,
    policePhoneContext: PolicePhoneContext?,
    authStateJson: String?,
    onSessionRefreshed: (previousAuthStateJson: String, OidcLoginSession) -> Unit,
    onSessionExpired: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val oidcLoginClient = remember(context) { AndroidOidcLoginClient(context) }
    val currentContext by rememberUpdatedState(policePhoneContext)
    val currentOnSessionRefreshed by rememberUpdatedState(onSessionRefreshed)
    val currentOnSessionExpired by rememberUpdatedState(onSessionExpired)

    DisposableEffect(oidcLoginClient) {
        onDispose { oidcLoginClient.dispose() }
    }

    LaunchedEffect(
        enabled,
        oidcLoginClient,
        policePhoneContext?.apiBaseUrl,
        authStateJson,
        policePhoneContext?.accessTokenExpiresAtEpochMs
    ) {
        if (!enabled) {
            return@LaunchedEffect
        }
        while (true) {
            val contextSnapshot = currentContext ?: return@LaunchedEffect
            val stateJson = authStateJson?.takeIf(String::isNotBlank) ?: return@LaunchedEffect
            delay(accessTokenRefreshDelayMs(contextSnapshot.accessTokenExpiresAtEpochMs))

            if (currentContext == null) return@LaunchedEffect
            when (val result = oidcLoginClient.refresh(stateJson)) {
                is OidcSessionRefreshResult.Refreshed -> currentOnSessionRefreshed(stateJson, result.session)
                OidcSessionRefreshResult.Unavailable -> delay(ACCESS_TOKEN_REFRESH_RETRY_MS)
                OidcSessionRefreshResult.AuthenticationRequired -> {
                    currentOnSessionExpired()
                    return@LaunchedEffect
                }
            }
        }
    }
}

private fun accessTokenRefreshDelayMs(accessTokenExpiresAtEpochMs: Long?): Long {
    val now = System.currentTimeMillis()
    val refreshAt =
        accessTokenExpiresAtEpochMs
            ?.minus(ACCESS_TOKEN_REFRESH_SKEW_MS)
            ?: now + ACCESS_TOKEN_REFRESH_FALLBACK_MS
    return (refreshAt - now).coerceAtLeast(0L)
}

@Composable
private fun MarkerAlertEffect(onAlert: (IncidentAlertUiState) -> Unit) {
    val context = LocalContext.current.applicationContext
    val currentOnAlert by rememberUpdatedState(onAlert)

    DisposableEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action != MarkerAlertSignal.ACTION) {
                        return
                    }
                    val route = IncidentFcmRouteMapper.route(intent.toIncidentFcmPayload())
                    if (route is IncidentFcmRoute.MarkerFocus) {
                        currentOnAlert(route.alert)
                    }
                }
            }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(MarkerAlertSignal.ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
}

@Composable
private fun IncidentAssignmentRefreshEffect(onRefresh: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val currentOnRefresh by rememberUpdatedState(onRefresh)

    DisposableEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == IncidentAssignmentRefreshSignal.ACTION) {
                        currentOnRefresh()
                    }
                }
            }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(IncidentAssignmentRefreshSignal.ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
}

private fun Intent.toIncidentFcmPayload(): IncidentFcmPayload = IncidentFcmPayload(
    eventId = getStringExtra(MarkerAlertSignal.EXTRA_EVENT_ID).orEmpty(),
    type = getStringExtra(MarkerAlertSignal.EXTRA_EVENT_TYPE).orEmpty(),
    incidentId = getStringExtra(MarkerAlertSignal.EXTRA_INCIDENT_ID).orEmpty(),
    markerId = getStringExtra(MarkerAlertSignal.EXTRA_MARKER_ID),
    locationLabel = getStringExtra(MarkerAlertSignal.EXTRA_LOCATION_LABEL)
)

@Composable
private fun IncidentClosedEffect(
    policePhoneContext: PolicePhoneContext?,
    currentIncidentId: String?,
    onClosed: (IncidentClosedOverlayState) -> Unit
) {
    val context = LocalContext.current.applicationContext
    val coroutineScope = rememberCoroutineScope()
    val currentPolicePhoneContext by rememberUpdatedState(policePhoneContext)
    val currentIncidentIdState by rememberUpdatedState(currentIncidentId)
    val currentOnClosed by rememberUpdatedState(onClosed)

    DisposableEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action != IncidentClosedSignal.ACTION) {
                        return
                    }
                    val payload = intent.toIncidentClosedFcmPayload() ?: return
                    coroutineScope.launch {
                        val phoneContext = currentPolicePhoneContext
                        val purgeResult =
                            if (phoneContext == null) {
                                null
                            } else {
                                runCatching {
                                    createIncidentClosedPurgeHook(context, phoneContext)
                                        .handleIncidentClosed(
                                            incidentId = payload.incidentId,
                                            policePhoneId = phoneContext.policePhoneId,
                                            closedAt = payload.closedAt,
                                            purgeRunId = payload.purgeRunId
                                        )
                                        .also { MarkerPhotoUploadStore(context).deleteAcked() }
                                }.getOrNull()
                            }
                        if (payload.incidentId == currentIncidentIdState) {
                            currentOnClosed(
                                IncidentClosedOverlayState(
                                    hasDraft = purgeResult?.hasUnsavedRecords == true,
                                    hasOnlyRecordsToSend = purgeResult?.hasOnlyRecordsToSend == true
                                )
                            )
                        }
                    }
                }
            }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(IncidentClosedSignal.ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
}

@Composable
private fun OperationalPeriodTransitionedEffect(onTransitioned: suspend (String, String, String?) -> Unit) {
    val context = LocalContext.current.applicationContext
    val coroutineScope = rememberCoroutineScope()
    val currentOnTransitioned by rememberUpdatedState(onTransitioned)

    DisposableEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val incidentId =
                        intent.getStringExtra(OperationalPeriodTransitionedSignal.EXTRA_INCIDENT_ID)
                            ?.takeIf(String::isNotBlank) ?: return
                    val opId =
                        intent.getStringExtra(OperationalPeriodTransitionedSignal.EXTRA_OP_ID)
                            ?.takeIf(String::isNotBlank) ?: return
                    val fromOpId = intent.getStringExtra(OperationalPeriodTransitionedSignal.EXTRA_FROM_OP_ID)
                    coroutineScope.launch { currentOnTransitioned(incidentId, opId, fromOpId) }
                }
            }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(OperationalPeriodTransitionedSignal.ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
}

private fun createIncidentClosedPurgeHook(
    context: Context,
    policePhoneContext: PolicePhoneContext
): LocalSyncPurgeHookAdapter {
    val database = SuriMapDatabaseProvider.database(context)
    val outboxReplay = createAuthorAwareOutboxReplay(context, policePhoneContext.apiBaseUrl)
    return LocalSyncPurgeHookAdapter(
        outboxDao = database.outboxDao(),
        localWriteDraftDao = database.localWriteDraftDao(),
        searchRecordingStateDao = database.searchRecordingStateDao(),
        closeDrainReplay = outboxReplay,
        scheduleReplay = OutboxReplayScheduler(WorkManager.getInstance(context))::schedule,
        apiBaseUrl = policePhoneContext.apiBaseUrl
    )
}

private fun Intent.toIncidentClosedFcmPayload(): IncidentClosedFcmPayload? {
    val incidentId = getStringExtra(IncidentClosedSignal.EXTRA_INCIDENT_ID)?.takeIf(String::isNotBlank)
        ?: return null
    val closedAt = getStringExtra(IncidentClosedSignal.EXTRA_CLOSED_AT)?.takeIf(String::isNotBlank)
        ?: return null
    val eventId = getStringExtra(IncidentClosedSignal.EXTRA_EVENT_ID).orEmpty()
    return IncidentClosedFcmPayload(
        eventId = eventId,
        incidentId = incidentId,
        closedAt = closedAt,
        purgeRunId = getStringExtra(IncidentClosedSignal.EXTRA_PURGE_RUN_ID)?.takeIf(String::isNotBlank)
            ?: eventId.ifBlank { "incident-closed:$incidentId:$closedAt" }
    )
}

@Composable
private fun NotificationPermissionEffect() {
    if (!BuildConfig.SURI_MAP_FIREBASE_MESSAGING_ENABLED || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return
    }
    val context = LocalContext.current
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            // The app can still receive data messages without notification permission.
        }

    LaunchedEffect(context) {
        if (
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
private fun FcmRegistrationEffect(policePhoneContext: PolicePhoneContext?) {
    val context = LocalContext.current.applicationContext

    LaunchedEffect(
        policePhoneContext?.policePhoneId,
        policePhoneContext?.apiBaseUrl,
        policePhoneContext?.accessToken,
        context
    ) {
        val readyContext = policePhoneContext ?: return@LaunchedEffect
        if (readyContext.accessToken.isNullOrBlank()) {
            return@LaunchedEffect
        }
        val accountId = readyContext.accountId ?: return@LaunchedEffect
        fcmRegistrationCoordinator(
            context = context,
            apiBaseUrl = readyContext.apiBaseUrl,
            accessTokenProvider = readyContext.accessTokenProvider()
        ).registerCurrentToken(accountId, readyContext.policePhoneId)
    }
}

private fun fcmRegistrationCoordinator(
    context: Context,
    apiBaseUrl: String,
    accessTokenProvider: AccessTokenProvider
): FcmRegistrationCoordinator {
    val authClient =
        AuthPhoneApiClient(
            apiClient = SuriMapApiClient(baseUrl = apiBaseUrl),
            accessTokenProvider = accessTokenProvider
        )
    return FcmRegistrationCoordinator(
        firebaseMessagingEnabled = BuildConfig.SURI_MAP_FIREBASE_MESSAGING_ENABLED,
        tokenProvider =
        if (BuildConfig.SURI_MAP_FIREBASE_MESSAGING_ENABLED) {
            FirebaseMessagingTokenProvider()
        } else {
            NoFcmTokenProvider
        },
        stateStore = SharedPreferencesFcmRegistrationStateStore(context),
        registerToken = authClient::registerFcmToken,
        revokeToken = authClient::revokeFcmToken
    )
}

// 로그아웃할 때와 세션이 만료됐을 때 같은 FCM 정리가 실행된다. 세션이 만료된 뒤의 서버 해제는 보통 401로 거절된다.
private fun startFcmLogoutCleanup(
    application: SuriMapApplication,
    apiBaseUrl: String,
    policePhoneId: String,
    accessToken: suspend () -> String?
): Job = fcmRegistrationCoordinator(
    context = application,
    apiBaseUrl = apiBaseUrl,
    accessTokenProvider = NoAccessTokenProvider
).startLogoutCleanup(application.fcmLogoutScope, policePhoneId, accessToken)

@Composable
private fun AccountHeartbeatEffect(scheduler: AccountHeartbeatScheduler, policePhoneContext: PolicePhoneContext?) {
    // Activity가 새로 만들어지면 옛 화면의 release가 새 화면의 hold보다 늦게 올 수 있어서, 화면마다 따로 잡는다.
    val holder = remember { AccountHeartbeatHolder() }
    val signedIn = !policePhoneContext?.accessToken.isNullOrBlank()
    val target =
        policePhoneContext?.let { AccountHeartbeatTarget(policePhoneId = it.policePhoneId, apiBaseUrl = it.apiBaseUrl) }
    LaunchedEffect(scheduler, signedIn) {
        scheduler.setSignedIn(signedIn)
    }
    DisposableEffect(scheduler, holder, target) {
        target?.let { scheduler.hold(holder, it) }
        onDispose { scheduler.release(holder) }
    }
}

@Composable
private fun BlockedOutboxRoute(
    incidentSessionState: IncidentSessionState,
    navController: NavHostController,
    clockSyncState: ClockSyncState,
    onSessionExpired: () -> Unit
) {
    val incidentContext = incidentSessionState.incidentContext
    val policePhoneContext = incidentSessionState.policePhoneContext
    val context = LocalContext.current.applicationContext
    val database = remember(context) { SuriMapDatabaseProvider.database(context) }
    val outboxDao = remember(database) { database.outboxDao() }
    val outboxRequeue = remember(outboxDao) { RoomOutboxRequeue(outboxDao) }
    val photoUploadStore = remember(context) { MarkerPhotoUploadStore(context) }
    val outboxReplayScheduler = remember(context) {
        OutboxReplayScheduler(WorkManager.getInstance(context))
    }
    val apiBaseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL
    val accessTokenProvider = policePhoneContext.accessTokenProvider()
    val requeueClient =
        remember(apiBaseUrl, policePhoneContext?.accessToken) {
            SyncApiClient(
                apiClient = SuriMapApiClient(baseUrl = apiBaseUrl),
                accessTokenProvider = accessTokenProvider
            )
        }
    val blockedOutboxRetry =
        BlockedOutboxRetry(
            outboxDao = outboxDao,
            outboxRequeue = outboxRequeue,
            photoUploads = photoUploadStore,
            syncClock = { incidentId -> clockSyncState.syncClockForIncident(incidentId, policePhoneContext) },
            clockSnapshot = clockSyncState::snapshot,
            requestRequeue = requeueClient::requeue,
            scheduleReplay = { incidentId, policePhoneId ->
                outboxReplayScheduler.schedule(
                    OutboxReplayWorkRequest(
                        incidentId = incidentId,
                        policePhoneId = policePhoneId,
                        apiBaseUrl = apiBaseUrl
                    )
                )
            },
            onSessionExpired = onSessionExpired
        )
    val loader = remember(outboxDao) {
        BlockedOutboxStateLoader(
            rowsByIncident = outboxDao::findVisibleByIncidentId,
            statusSummary = outboxDao::statusSummary
        )
    }
    val coroutineScope = rememberCoroutineScope()
    var refreshNonce by remember { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var retrying by remember { mutableStateOf(false) }
    var retryNotice by remember(incidentContext?.incidentId) { mutableStateOf<BlockedOutboxRetryNotice?>(null) }
    var state by remember {
        mutableStateOf(
            BlockedOutboxUiState(
                title = "미전송 진단",
                subtitle = "사건 선택 필요",
                blockedItems = emptyList(),
                pendingSummary = null
            )
        )
    }

    LaunchedEffect(
        incidentContext?.incidentId,
        policePhoneContext?.policePhoneId,
        policePhoneContext?.accountId,
        refreshNonce,
        loader
    ) {
        if (refreshNonce > 0) {
            refreshing = true
        }
        try {
            state =
                loader.load(
                    BlockedOutboxQuery(
                        incidentId = incidentContext?.incidentId,
                        policePhoneId = policePhoneContext?.policePhoneId,
                        accountId = policePhoneContext?.accountId
                    )
                )
        } finally {
            refreshing = false
        }
    }

    BlockedOutboxScreen(
        state = state,
        onBack = { navController.navigateToIncidentHomeRoot() },
        onOpenSupportGuide = {},
        onRefresh = {
            retryNotice = null
            refreshNonce += 1
        },
        refreshing = refreshing || retrying,
        retryNotice = retryNotice,
        onRetry = { item ->
            if (!retrying) {
                retrying = true
                retryNotice = null
                coroutineScope.launch {
                    try {
                        retryNotice = blockedOutboxRetry.retry(item.operationId)
                        refreshNonce += 1
                    } finally {
                        retrying = false
                    }
                }
            }
        }
    )
}

@Composable
private fun HandoverSummaryRoute(
    incidentSessionState: IncidentSessionState,
    navController: NavHostController,
    clockSyncState: ClockSyncState,
    searchDuty: SearchDutyCoordinator,
    onDutyEnded: (String) -> Unit,
    mode: DutyHandoverScreenMode = DutyHandoverScreenMode.HandoverFinalize
) {
    val incidentContext = incidentSessionState.incidentContext
    val policePhoneContext = incidentSessionState.policePhoneContext
    val sessionContext = incidentContext.toHandoverSessionContext(policePhoneContext)
    val context = LocalContext.current.applicationContext
    val apiBaseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL
    val accessTokenProvider = policePhoneContext.accessTokenProvider()
    val loader =
        remember(apiBaseUrl, policePhoneContext?.accessToken) {
            DutyHandoverStateLoader(
                handoverTimeline = { operationalPeriodId, query ->
                    HandoverTimelineReadRepository(
                        apiClient = SuriMapApiClient(baseUrl = apiBaseUrl),
                        accessTokenProvider = accessTokenProvider
                    ).get(operationalPeriodId, query)
                },
                handoverMemos = { query ->
                    HandoverMemoRepository(
                        apiClient = SuriMapApiClient(baseUrl = apiBaseUrl),
                        accessTokenProvider = accessTokenProvider
                    ).listHandoverMemos(query)
                },
                dutyShifts = { query ->
                    DutyShiftRepository(
                        apiClient = SuriMapApiClient(baseUrl = apiBaseUrl),
                        accessTokenProvider = accessTokenProvider
                    ).listDutyShifts(query)
                },
                searchHistorySummaries = { operationalPeriodId, query ->
                    SearchHistorySummaryReadRepository(
                        apiClient = SuriMapApiClient(baseUrl = apiBaseUrl),
                        accessTokenProvider = accessTokenProvider
                    ).list(operationalPeriodId, query)
                }
            )
        }
    var handoverState by remember(loader, sessionContext) {
        mutableStateOf(loader.fallback(sessionContext))
    }
    var selectedDutyShiftId by remember(sessionContext) { mutableStateOf<String?>(null) }
    var selectedHandoverTab by remember(sessionContext) { mutableStateOf(DutyHandoverTab.Replay) }
    var selectedOriginalRecordKey by remember(sessionContext) { mutableStateOf<String?>(null) }
    var replayControlState by remember(sessionContext) { mutableStateOf(HandoverReplayControlUiState()) }
    var endingDutyShift by remember(sessionContext) { mutableStateOf(false) }
    var refreshNonce by remember(sessionContext) { mutableStateOf(0) }
    var refreshing by remember(sessionContext) { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(loader, sessionContext, selectedDutyShiftId, refreshNonce) {
        if (refreshNonce > 0) {
            refreshing = true
        }
        try {
            handoverState = loader.fallback(sessionContext)
            handoverState =
                loader.load(
                    context = sessionContext,
                    selectedDutyShiftId = selectedDutyShiftId
                )
        } finally {
            refreshing = false
        }
    }
    val replayControlDurationMs = handoverState.replayControl.displayDurationMs
    val currentReplayControl = replayControlState.withDuration(replayControlDurationMs)
    LaunchedEffect(
        currentReplayControl.playing,
        currentReplayControl.displayPlayheadMs,
        currentReplayControl.displayDurationMs,
        currentReplayControl.speed
    ) {
        if (currentReplayControl.playing) {
            delay(250L)
            replayControlState = currentReplayControl.advanceBy(250L)
        }
    }
    LaunchedEffect(handoverState.records, selectedOriginalRecordKey) {
        val selectedKey = selectedOriginalRecordKey ?: return@LaunchedEffect
        if (handoverState.records.none { record -> record.sourceKey == selectedKey }) {
            selectedOriginalRecordKey = null
        }
    }
    LaunchedEffect(
        sessionContext.incidentId,
        sessionContext.policePhoneId,
        policePhoneContext?.apiBaseUrl,
        policePhoneContext?.accessToken
    ) {
        clockSyncState.syncClockForIncident(sessionContext.incidentId, policePhoneContext)
    }

    DutyHandoverScreen(
        mode = mode,
        state =
        handoverState.copy(
            selectedTab = selectedHandoverTab,
            selectedOriginalRecordKey = selectedOriginalRecordKey,
            replayControl = currentReplayControl,
            canEndDutyShift =
            mode == DutyHandoverScreenMode.HandoverFinalize &&
                !sessionContext.dutyShiftId.isNullOrBlank(),
            canWriteMemo = incidentContext?.onDuty == true,
            endingDutyShift = endingDutyShift
        ),
        mapState = policePhoneContext.toMapLibreRuntimeMapState(),
        onBack = {
            when (mode) {
                DutyHandoverScreenMode.WorkStatus -> navController.navigateToIncidentTopLevel(
                    PolicePhoneRoute.SearchMap
                )
                DutyHandoverScreenMode.HandoverFinalize -> navController.navigateToIncidentHomeRoot()
            }
        },
        onWriteMemo = { navController.navigateToSingleTop(PolicePhoneRoute.HandoverMemo) },
        onOpenSearch = { navController.navigateToIncidentTopLevel(PolicePhoneRoute.SearchMap) },
        onSelectTab = { selectedHandoverTab = it },
        onSelectDutyShift = { dutyShiftId ->
            selectedDutyShiftId = dutyShiftId
            replayControlState = HandoverReplayControlUiState()
        },
        onReplayPlayPause = {
            replayControlState = currentReplayControl.togglePlaying()
        },
        onReplaySeek = { playheadMs ->
            replayControlState = currentReplayControl.seekTo(playheadMs)
        },
        onReplaySpeedSelect = { speed ->
            replayControlState = currentReplayControl.selectSpeed(speed)
        },
        onSelectOriginalRecord = { record ->
            selectedOriginalRecordKey = record.sourceKey
            selectedHandoverTab = DutyHandoverTab.Report
        },
        onRefresh = { refreshNonce += 1 },
        refreshing = refreshing,
        onEndDutyShift = {
            coroutineScope.launch {
                if (endingDutyShift) {
                    return@launch
                }
                endingDutyShift = true
                clockSyncState.syncClockForIncident(sessionContext.incidentId, policePhoneContext)
                // 저장하는 동안 사용자가 화면을 떠나도 기록과 화면 상태가 어긋나지 않게 끝까지 처리한다.
                val result =
                    withContext(NonCancellable) {
                        searchDuty.endDuty(incidentContext.toDutyShiftWriteContext(policePhoneContext)).also {
                            if (it !is DutyShiftWriteResult.Blocked && incidentContext != null) {
                                onDutyEnded(incidentContext.incidentId)
                                incidentSessionState.endDuty(incidentContext.incidentId, incidentContext.currentOpId)
                            }
                        }
                    }
                endingDutyShift = false
                if (result is DutyShiftWriteResult.Enqueued) {
                    navController.navigateToIncidentHomeRoot()
                } else {
                    context.showRecordSaveFailure()
                }
            }
        }
    )
}

@Composable
private fun HandoverMemoRoute(
    incidentSessionState: IncidentSessionState,
    navController: NavHostController,
    clockSyncState: ClockSyncState,
    onMemoSaved: (Boolean) -> Unit
) {
    val incidentContext = incidentSessionState.incidentContext
    val policePhoneContext = incidentSessionState.policePhoneContext
    val sessionContext = incidentContext.toHandoverSessionContext(policePhoneContext)
    val context = LocalContext.current.applicationContext
    val database = remember(context) { SuriMapDatabaseProvider.database(context) }
    val outboxReplayScheduler = remember(context) {
        OutboxReplayScheduler(WorkManager.getInstance(context))
    }
    val syncClient =
        remember(database, outboxReplayScheduler, policePhoneContext?.apiBaseUrl) {
            SchedulingSyncClient(
                delegate = RoomSyncClient(database),
                scheduleReplay = outboxReplayScheduler::schedule,
                apiBaseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL
            )
        }
    val recorder = remember(syncClient, clockSyncState) {
        HandoverMemoLocalRecorder(
            syncClient = syncClient,
            clockOffsetMs = clockSyncState::clockOffsetMs,
            clockSyncedAt = clockSyncState::clockSyncedAt
        )
    }
    val coroutineScope = rememberCoroutineScope()
    // 근무 ID는 작성하는 도중에도 채워지므로 key에서 뺀다.
    var memoState by rememberSaveable(sessionContext.copy(dutyShiftId = null), saver = HandoverMemoUiStateSaver) {
        mutableStateOf(HandoverMemoUiState.default().withContext(sessionContext))
    }
    var showDiscardConfirm by remember(sessionContext) { mutableStateOf(false) }
    fun leaveMemoScreen() {
        navController.navigateToSingleTop(PolicePhoneRoute.HandoverSummary)
    }
    fun requestBack() {
        if (memoState.memoText.isBlank()) {
            leaveMemoScreen()
        } else {
            showDiscardConfirm = true
        }
    }
    BackHandler { requestBack() }

    LaunchedEffect(
        sessionContext.incidentId,
        policePhoneContext?.policePhoneId,
        policePhoneContext?.apiBaseUrl,
        policePhoneContext?.accessToken
    ) {
        clockSyncState.syncClockForIncident(sessionContext.incidentId, policePhoneContext)
    }

    HandoverMemoScreen(
        state = memoState.copy(onDuty = incidentContext?.onDuty == true),
        onBack = ::requestBack,
        onSelectTarget = { target ->
            memoState = memoState.copy(selectedTarget = target).withTargetContext(sessionContext)
        },
        onMemoChange = { memo ->
            memoState = memoState.copy(memoText = memo)
        },
        onSave = {
            coroutineScope.launch {
                memoState = memoState.copy(saving = true)
                clockSyncState.syncClockForIncident(sessionContext.incidentId, policePhoneContext)
                when (
                    recorder.createMemo(
                        context = sessionContext.toHandoverWriteContext(),
                        input = memoState.toHandoverMemoInput(sessionContext)
                    )
                ) {
                    HandoverWriteResult.Blocked, is HandoverWriteResult.Rejected -> {
                        memoState = memoState.copy(saving = false)
                        context.showRecordSaveFailure()
                    }

                    is HandoverWriteResult.Enqueued -> {
                        onMemoSaved(true)
                        leaveMemoScreen()
                    }
                }
            }
        }
    )
    if (showDiscardConfirm) {
        ConfirmLeaveDialog(
            title = "작성 중인 메모를 폐기할까요?",
            body = "저장하지 않은 인수인계 메모는 사라집니다.",
            dismissText = "계속 작성",
            confirmText = "폐기",
            onDismiss = { showDiscardConfirm = false },
            onConfirm = {
                showDiscardConfirm = false
                leaveMemoScreen()
            }
        )
    }
}

@Composable
private fun SearchMapRoute(
    incidentSessionState: IncidentSessionState,
    navController: NavHostController,
    focusMarkerId: String? = null,
    clockSyncState: ClockSyncState,
    mapViewHandle: MapLibreMapViewHandle? = null,
    recordingSession: SearchRecordingSessionState,
    onRecordingSessionChanged: (SearchRecordingSessionState) -> Unit,
    searchDuty: SearchDutyCoordinator,
    searchPathRecorder: SearchPathLocalRecorder,
    searchPathLocationRecorder: SearchPathLocationRecorder,
    locationUpdates: AndroidLocationUpdates,
    recordingLocationFix: GpsLocationFix?,
    cachedSearchMapState: SearchMapUiState? = null,
    restoredViewportBounds: SearchMapViewportBounds? = null,
    onSearchMapStateChanged: (String, SearchMapUiState) -> Unit = { _, _ -> },
    onViewportBoundsChanged: (String, SearchMapViewportBounds) -> Unit = { _, _ -> },
    onOpenBlockedOutbox: () -> Unit,
    onRequestIncidentExit: () -> Unit,
    onSearchPathEnded: (pendingSync: Boolean) -> Unit
) {
    val incidentContext = incidentSessionState.incidentContext
    val policePhoneContext = incidentSessionState.policePhoneContext
    val context = LocalContext.current.applicationContext
    val database = remember(context) { SuriMapDatabaseProvider.database(context) }
    val outboxDao = remember(database) { database.outboxDao() }
    val offlinePackageInstallationDao = remember(database) { database.offlinePackageInstallationDao() }
    val sessionContext = incidentContext.toSearchMapSessionContext(policePhoneContext)
    val initialRestoredViewportBounds = remember(sessionContext.incidentId) { restoredViewportBounds }
    val accessTokenProvider = policePhoneContext.accessTokenProvider()
    val apiBaseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL
    val dutyShiftReadRepository =
        remember(apiBaseUrl, policePhoneContext?.accessToken) {
            DutyShiftRepository(
                apiClient =
                SuriMapApiClient(
                    baseUrl = apiBaseUrl
                ),
                accessTokenProvider = accessTokenProvider
            )
        }
    val outboxReplayScheduler = remember(context) {
        OutboxReplayScheduler(WorkManager.getInstance(context))
    }
    val syncClient =
        remember(database, outboxReplayScheduler, apiBaseUrl) {
            SchedulingSyncClient(
                delegate = RoomSyncClient(database),
                scheduleReplay = outboxReplayScheduler::schedule,
                apiBaseUrl = apiBaseUrl
            )
        }
    val immediateOutboxReplay =
        remember(context, apiBaseUrl, policePhoneContext?.accessToken) {
            createAuthorAwareOutboxReplay(context, apiBaseUrl)
        }
    val boundaryAlertRecorder = remember(syncClient, clockSyncState) {
        SearchAreaBoundaryAlertLocalRecorder(
            syncClient = syncClient,
            clockOffsetMs = clockSyncState::clockOffsetMs,
            clockSyncedAt = clockSyncState::clockSyncedAt
        )
    }
    val markerRecorder = remember(syncClient, database, clockSyncState) {
        MarkerLocalRecorder(
            syncClient = syncClient,
            localMarkerDao = database.localMarkerDao(),
            clockOffsetMs = clockSyncState::clockOffsetMs,
            clockSyncedAt = clockSyncState::clockSyncedAt
        )
    }
    val photoUploadStore = remember(context) { MarkerPhotoUploadStore(context) }
    val photoUploadScheduler = remember(context) { MarkerPhotoUploadScheduler(WorkManager.getInstance(context)) }
    val coroutineScope = rememberCoroutineScope()
    val loader =
        remember(apiBaseUrl, policePhoneContext?.accessToken, database, outboxDao) {
            SearchMapStateLoader(
                incidentDetail = { incidentId ->
                    IncidentReadRepository(
                        apiClient =
                        SuriMapApiClient(
                            baseUrl = apiBaseUrl
                        ),
                        accessTokenProvider = accessTokenProvider
                    ).detail(incidentId)
                },
                overallSearchArea = { incidentId ->
                    SearchAreaReadRepository(
                        apiClient =
                        SuriMapApiClient(
                            baseUrl = apiBaseUrl
                        ),
                        accessTokenProvider = accessTokenProvider
                    ).activeOverall(incidentId)
                },
                opSearchAreas = { incidentId, opId ->
                    SearchAreaReadRepository(
                        apiClient =
                        SuriMapApiClient(
                            baseUrl = apiBaseUrl
                        ),
                        accessTokenProvider = accessTokenProvider
                    ).list(incidentId = incidentId, opId = opId, status = "ACTIVE")
                },
                searchPaths = { query ->
                    SearchPathRepository(
                        apiClient =
                        SuriMapApiClient(
                            baseUrl = apiBaseUrl
                        ),
                        accessTokenProvider = accessTokenProvider
                    ).listSearchPaths(query)
                },
                liveMarkers = { query ->
                    MarkerRepository(
                        apiClient =
                        SuriMapApiClient(
                            baseUrl = apiBaseUrl
                        ),
                        accessTokenProvider = accessTokenProvider
                    ).listMarkers(query)
                },
                mapRevisions = { mapContext ->
                    val incidentId = mapContext.incidentId?.takeIf(String::isNotBlank)
                    if (incidentId == null) {
                        com.surimap.core.network.SuriMapApiResponse(statusCode = 404, body = null, errorCode = null)
                    } else {
                        SearchMapRevisionRepository(
                            apiClient =
                            SuriMapApiClient(
                                baseUrl = apiBaseUrl
                            ),
                            accessTokenProvider = accessTokenProvider
                        ).revisions(
                            SearchMapRevisionQuery(
                                incidentId = incidentId,
                                opId = mapContext.currentOpId,
                                policePhoneId = mapContext.policePhoneId
                            )
                        )
                    }
                },
                initialMarkers = { incidentId, policePhoneId ->
                    OfflinePackageRepository(
                        apiClient =
                        SuriMapApiClient(
                            baseUrl = apiBaseUrl
                        ),
                        accessTokenProvider = accessTokenProvider
                    ).manifest(
                        OfflinePackageManifestQuery(
                            incidentId = incidentId,
                            policePhoneId = policePhoneId
                        )
                    )
                },
                outboxSummary = outboxDao::statusSummary,
                pendingMarkers = database.localMarkerDao()::findPendingByIncidentAndPolicePhone,
                responseCache = RoomSearchMapResponseCache(database),
                recordingStateStore = RoomSearchRecordingStateStore(database)
            )
        }
    var searchMapState by remember(
        sessionContext.incidentId,
        sessionContext.currentOpId,
        sessionContext.policePhoneId,
        sessionContext.accountId
    ) {
        mutableStateOf(
            (
                cachedSearchMapState ?: SearchMapStateLoader()
                    .fallbackForRemember(sessionContext)
                    .restoreViewport(initialRestoredViewportBounds)
                )
                .withFocusedMarker(focusMarkerId ?: cachedSearchMapState?.focusedMarkerId)
        )
    }
    var elapsedTickerNowMs by remember(
        sessionContext.incidentId,
        sessionContext.currentOpId,
        sessionContext.policePhoneId,
        sessionContext.accountId
    ) {
        mutableStateOf(System.currentTimeMillis())
    }
    var localWarningTickerNowMs by remember(
        sessionContext.incidentId,
        sessionContext.policePhoneId
    ) {
        mutableStateOf(System.currentTimeMillis())
    }
    var currentDutyShiftStartedAt by remember(sessionContext) {
        mutableStateOf<Instant?>(null)
    }
    var lastSeenHandoverAt by remember(sessionContext) {
        mutableStateOf(context.readLastSeenHandoverAt(sessionContext))
    }
    var bottomPanelExpanded by rememberSaveable(
        sessionContext.incidentId,
        sessionContext.policePhoneId,
        sessionContext.accountId
    ) { mutableStateOf(false) }
    val debugCurrentLocationFix = remember { debugCurrentLocationFix() }
    var latestLocationFix by remember { mutableStateOf(debugCurrentLocationFix ?: recordingLocationFix) }
    var latestGpsLocationFix by remember { mutableStateOf(recordingLocationFix) }
    val boundaryMonitor = remember(
        sessionContext.incidentId,
        sessionContext.currentOpId,
        sessionContext.policePhoneId
    ) { SearchAreaBoundaryMonitor() }
    var markerSheetOpen by remember { mutableStateOf(false) }
    var markerDetailModalId by rememberSaveable(sessionContext.incidentId) { mutableStateOf<String?>(null) }
    var markerSheetState by remember { mutableStateOf(MarkerCreateSheetUiState.default()) }
    var showMarkerDiscardConfirm by remember { mutableStateOf(false) }
    var showSearchLeaveConfirm by remember { mutableStateOf(false) }
    var showOtherIncidentDuty by remember { mutableStateOf(false) }
    val createPhotoUploads by remember(
        photoUploadStore,
        markerSheetState.draftMarkerId,
        sessionContext.accountId
    ) {
        photoUploadStore.observe(
            markerId = markerSheetState.draftMarkerId,
            accountId = sessionContext.accountId.orEmpty(),
            purpose = MarkerPhotoUploadPurpose.CREATE
        )
    }.collectAsState(initial = emptyList())
    val unsavedCreatePhotos by remember(
        photoUploadStore,
        markerSheetState.draftMarkerId,
        sessionContext.incidentId,
        sessionContext.accountId
    ) {
        photoUploadStore.observeUnsavedMarkerPhotos(
            incidentId = sessionContext.incidentId.orEmpty(),
            accountId = sessionContext.accountId.orEmpty(),
            draftMarkerId = markerSheetState.draftMarkerId
        )
    }.collectAsState(initial = emptyList())
    var pendingCreateCameraPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCurrentLocationCenter by remember { mutableStateOf(false) }
    val localWarningMonitor = remember(
        sessionContext.incidentId,
        sessionContext.policePhoneId,
        sessionContext.accountId
    ) { LocalWarningMonitor() }
    var localWarningSnapshot by remember(
        sessionContext.incidentId,
        sessionContext.policePhoneId,
        sessionContext.accountId
    ) {
        mutableStateOf(LocalWarningSnapshot(emptySet()))
    }
    var batterySnapshot by remember { mutableStateOf(context.currentBatterySnapshot()) }
    // 업무폰 DB에서 설치 상태를 읽기 전에는 null이다. 읽었는데 설치 기록이 없으면 installation이 null이다.
    val offlinePackageInstallationRead by remember(
        sessionContext.incidentId,
        sessionContext.policePhoneId,
        offlinePackageInstallationDao
    ) {
        val incidentId = sessionContext.incidentId?.takeIf(String::isNotBlank)
        val policePhoneId = sessionContext.policePhoneId?.takeIf(String::isNotBlank)
        if (incidentId == null || policePhoneId == null) {
            flowOf(OfflinePackageInstallationRead(null))
        } else {
            offlinePackageInstallationDao
                .observe(incidentId = incidentId, policePhoneId = policePhoneId)
                .map(::OfflinePackageInstallationRead)
        }
    }.collectAsState(initial = null)
    val outboxSummaryForWarnings by remember(
        sessionContext.incidentId,
        sessionContext.policePhoneId,
        sessionContext.accountId,
        outboxDao
    ) {
        val incidentId = sessionContext.incidentId?.takeIf(String::isNotBlank)
        val policePhoneId = sessionContext.policePhoneId?.takeIf(String::isNotBlank)
        if (incidentId == null || policePhoneId == null) {
            flowOf(null)
        } else {
            outboxDao.observeStatusSummary(incidentId, policePhoneId, sessionContext.accountId)
        }
    }.collectAsState(initial = null)

    UnsentOutboxReplayEffect(
        incidentId = sessionContext.incidentId,
        policePhoneId = sessionContext.policePhoneId,
        apiBaseUrl = apiBaseUrl,
        outboxDao = outboxDao,
        scheduleReplay = outboxReplayScheduler::schedule
    )

    fun centerMapOnCurrentLocation(fix: GpsLocationFix) {
        latestLocationFix = fix
        pendingCurrentLocationCenter = false
        searchMapState = searchMapState.withFocusedMarker(null).centerOnCurrentLocation(fix)
    }

    fun requestCurrentLocationCenter() {
        val lastKnownFix = latestLocationFix ?: debugCurrentLocationFix ?: locationUpdates.lastKnownFix()
        if (lastKnownFix != null) {
            centerMapOnCurrentLocation(lastKnownFix)
        } else {
            pendingCurrentLocationCenter = true
        }
    }

    fun openHandoverFromSearchMap() {
        val seenAt = currentDutyShiftStartedAt ?: Instant.now()
        context.writeLastSeenHandoverAt(sessionContext, seenAt)
        lastSeenHandoverAt = seenAt
        navController.navigateToIncidentTopLevel(PolicePhoneRoute.HandoverSummary)
    }

    fun requestMarkerSheetDismiss() {
        if (markerSheetState.saveStatus == MarkerSaveStatus.Saving) {
            return
        }
        if (markerSheetState.hasUnsavedCreateDraft()) {
            showMarkerDiscardConfirm = true
        } else {
            markerSheetOpen = false
        }
    }

    suspend fun startSearch() {
        clockSyncState.syncClockForIncident(sessionContext.incidentId, policePhoneContext)
        withContext(NonCancellable) {
            when (val result = searchDuty.startSearch(incidentContext.toDutyShiftWriteContext(policePhoneContext))) {
                is SearchStartResult.Started -> {
                    val now = System.currentTimeMillis()
                    onRecordingSessionChanged(recordingSession.start(result.searchPathId, now))
                    incidentSessionState.startDuty(result.duty)
                    elapsedTickerNowMs = now
                }
                SearchStartResult.OnDutyInOtherIncident -> showOtherIncidentDuty = true
                SearchStartResult.Blocked -> context.showRecordSaveFailure()
            }
        }
    }

    var pendingLocationPermissionAction by remember {
        mutableStateOf<SearchMapLocationPermissionAction?>(null)
    }
    val locationPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grantResults ->
            val action = pendingLocationPermissionAction
            pendingLocationPermissionAction = null
            if (grantResults.values.any { it }) {
                when (action) {
                    SearchMapLocationPermissionAction.StartSearch -> {
                        coroutineScope.launch { startSearch() }
                    }

                    SearchMapLocationPermissionAction.CenterMap -> requestCurrentLocationCenter()
                    null -> Unit
                }
            }
        }

    fun beginCreatePhotoUpload(uri: Uri) {
        val current = markerSheetState
        if (!current.canAttachPhoto) {
            return
        }
        coroutineScope.launch {
            val upload =
                context.markerPhotoUploadPayload(markerId = current.draftMarkerId, uri = uri)?.let { payload ->
                    photoUploadStore.save(
                        context = sessionContext.toMarkerWriteContext(),
                        purpose = MarkerPhotoUploadPurpose.CREATE,
                        payload = payload
                    )
                }
            if (upload == null) {
                context.showMarkerPhotoSaveFailure()
                return@launch
            }
            photoUploadScheduler.schedule(upload.uploadId, apiBaseUrl)
            clockSyncState.syncClockForIncident(sessionContext.incidentId, policePhoneContext)
        }
    }

    suspend fun restartCreatePhotoUpload(uploadId: String, draftMarkerId: String) {
        val opId = sessionContext.currentOpId ?: return
        photoUploadStore.restart(uploadId, draftMarkerId, opId)
        photoUploadScheduler.schedule(uploadId, apiBaseUrl)
    }

    LaunchedEffect(createPhotoUploads) {
        val photos = createPhotoUploads.toCreatePhotoUiStates()
        markerSheetState = markerSheetState.copy(photos = photos, photoCount = photos.size)
    }
    // 앱이 꺼지거나 작성 계정이 로그아웃해 끝나지 않은 사진 첨부를 이어 가고, 서버에 반영된 사진의 원본을 지운다.
    LaunchedEffect(sessionContext.incidentId, sessionContext.accountId, apiBaseUrl) {
        photoUploadStore.deleteAcked()
        photoUploadStore.unfinishedAttachments(
            incidentId = sessionContext.incidentId.orEmpty(),
            accountId = sessionContext.accountId.orEmpty()
        ).forEach { upload -> photoUploadScheduler.schedule(upload.uploadId, apiBaseUrl) }
    }

    val createPhotoPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let { selected -> beginCreatePhotoUpload(selected) }
        }
    val createPhotoCapture =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
            val capturedUri = pendingCreateCameraPhotoUri
            pendingCreateCameraPhotoUri = null
            if (capturedUri != null && (captured || context.hasReadableMarkerPhoto(capturedUri))) {
                beginCreatePhotoUpload(capturedUri)
            }
        }

    LaunchedEffect(
        sessionContext.incidentId,
        sessionContext.policePhoneId,
        policePhoneContext?.apiBaseUrl,
        policePhoneContext?.accessToken
    ) {
        clockSyncState.syncClockForIncident(sessionContext.incidentId, policePhoneContext)
        latestGpsLocationFix = locationUpdates.lastKnownFix()
        latestLocationFix = debugCurrentLocationFix ?: latestGpsLocationFix
    }

    LaunchedEffect(
        dutyShiftReadRepository,
        sessionContext.incidentId,
        sessionContext.currentOpId,
        sessionContext.currentDutyShiftId,
        sessionContext.policePhoneId
    ) {
        currentDutyShiftStartedAt = dutyShiftReadRepository.currentDutyShiftStartedAt(sessionContext)
        lastSeenHandoverAt = context.readLastSeenHandoverAt(sessionContext)
    }

    suspend fun loadServerStatePreservingMapContent(): SearchMapUiState = loader
        .load(sessionContext) { overallLoaded ->
            searchMapState = searchMapState.withOverallSearchAreaFrom(overallLoaded)
        }
        .withFocusedMarker(focusMarkerId ?: searchMapState.focusedMarkerId)
        .preserveMapContentFrom(searchMapState)

    LaunchedEffect(loader, sessionContext, focusMarkerId) {
        focusMarkerId
            ?.takeIf(String::isNotBlank)
            ?.let { markerId ->
                searchMapState = searchMapState.withFocusedMarker(markerId)
            }
        loader.cached(sessionContext)
            ?.withFocusedMarker(focusMarkerId ?: searchMapState.focusedMarkerId)
            ?.preserveMapContentFrom(searchMapState)
            ?.let { cachedState ->
                searchMapState = cachedState
            }
        suspend fun refreshServerState() {
            searchMapState = loadServerStatePreservingMapContent()
        }
        val incidentId = sessionContext.incidentId?.takeIf(String::isNotBlank)
        val policePhoneId = sessionContext.policePhoneId?.takeIf(String::isNotBlank)
        if (incidentId == null || policePhoneId == null) {
            refreshServerState()
            return@LaunchedEffect
        }
        launch {
            outboxDao.observeStatusSummary(incidentId, policePhoneId, sessionContext.accountId).collect {
                refreshServerState()
            }
        }
        while (true) {
            delay(SEARCH_MAP_SERVER_REFRESH_MS)
            refreshServerState()
        }
    }

    LaunchedEffect(sessionContext.incidentId, searchMapState) {
        sessionContext.incidentId
            ?.takeIf(String::isNotBlank)
            ?.let { incidentId -> onSearchMapStateChanged(incidentId, searchMapState) }
    }

    DisposableEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(receiverContext: Context?, intent: Intent?) {
                    batterySnapshot = intent?.toBatterySnapshot() ?: context.currentBatterySnapshot()
                }
            }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = context.registerReceiver(receiver, filter)
        batterySnapshot = sticky?.toBatterySnapshot() ?: context.currentBatterySnapshot()
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    LaunchedEffect(sessionContext.incidentId, sessionContext.policePhoneId) {
        while (true) {
            localWarningTickerNowMs = System.currentTimeMillis()
            delay(5_000L)
        }
    }

    val serverActiveSearchPathId = searchMapState.activeSearchPathId(onDuty = incidentContext?.onDuty == true)
    val serverActiveSearchPathStartedAtMs = searchMapState.activeSearchPathStartedAtEpochMs
    val displayedLifecycle = recordingSession.displayedLifecycle(
        baseLifecycleStatus = searchMapState.lifecycleStatus,
        serverActiveSearchPathId = serverActiveSearchPathId
    )
    val activeSearchPathId = recordingSession.effectiveSearchPathId(serverActiveSearchPathId)
    val handoverPromptState =
        HandoverPromptUiState(
            currentDutyShiftStartedAt = currentDutyShiftStartedAt,
            lastSeenHandoverAt = lastSeenHandoverAt
        )
    val displayedSearchMapState =
        searchMapState.copy(
            lifecycleStatus = displayedLifecycle,
            onDuty = incidentContext?.onDuty == true,
            elapsedLabel = recordingSession.elapsedLabel(elapsedTickerNowMs),
            bottomPanelExpanded = bottomPanelExpanded,
            handoverPrompt = handoverPromptState,
            localWarnings = LocalWarningUiState.from(localWarningSnapshot)
        ).withCurrentLocationViewport(latestLocationFix)
    val currentAssignedBoundaries by rememberUpdatedState(displayedSearchMapState.assignedTeamSearchAreaBoundaries())
    BackHandler {
        when {
            markerSheetOpen -> requestMarkerSheetDismiss()
            displayedLifecycle == SearchLifecycleStatus.Active ||
                displayedLifecycle == SearchLifecycleStatus.Paused -> showSearchLeaveConfirm = true
            else -> onRequestIncidentExit()
        }
    }

    LaunchedEffect(
        localWarningTickerNowMs,
        batterySnapshot,
        offlinePackageInstallationRead,
        outboxSummaryForWarnings
    ) {
        // 설치 상태를 읽기 전에 "패키지 없음"으로 계산하면 오프라인 패키지를 다 받은 사건에서도 경고가 깜빡인다.
        // 그래서 읽은 뒤에만 경고를 계산한다. 가드와 계산에 같은 값을 쓰도록 여기에서 한 번 읽는다.
        val offlinePackageInstallation = (offlinePackageInstallationRead ?: return@LaunchedEffect).installation
        val nowMs = localWarningTickerNowMs
        val readyVersion = offlinePackageInstallation?.readyManifestVersion
        val packageStatus = if (readyVersion != null) "READY" else offlinePackageInstallation?.status ?: "MISSING"
        val manifestVersion = (readyVersion ?: offlinePackageInstallation?.manifestVersion)?.toString()
        val packageAvailability =
            PackageAvailabilityInputAdapter.fromS7Status(
                status = packageStatus,
                manifestVersion = manifestVersion,
                activeManifestVersion = manifestVersion,
                failedRequiredItemKeys =
                if (readyVersion == null && (offlinePackageInstallation?.failedItems ?: 0) > 0) {
                    setOf("offline-package-required-item")
                } else {
                    emptySet()
                }
            )
        localWarningSnapshot =
            localWarningMonitor.evaluate(
                LocalWarningSignals(
                    nowMs = nowMs,
                    batteryPercent = batterySnapshot.percent,
                    batteryCharging = batterySnapshot.charging,
                    packageAvailability = packageAvailability,
                    offlineRecordingStartedAtMs = outboxSummaryForWarnings?.oldestPendingClientRequestedAt,
                    lastSuccessfulSyncAtMs = null,
                    networkConnected = searchMapState.syncStatus != SearchMapSyncStatus.Offline,
                    pendingOutboxCount = outboxSummaryForWarnings?.normalUnsentCount ?: 0
                )
            )
    }

    LaunchedEffect(displayedLifecycle, activeSearchPathId, serverActiveSearchPathStartedAtMs) {
        if (displayedLifecycle == SearchLifecycleStatus.Active && activeSearchPathId != null) {
            val now = System.currentTimeMillis()
            onRecordingSessionChanged(
                recordingSession.ensureActiveStarted(
                    searchPathId = activeSearchPathId,
                    nowMs = now,
                    serverStartedAtMs = serverActiveSearchPathStartedAtMs
                )
            )
            elapsedTickerNowMs = now
            while (true) {
                delay(1_000L)
                elapsedTickerNowMs = System.currentTimeMillis()
            }
        }
    }

    LaunchedEffect(recordingLocationFix, activeSearchPathId, displayedLifecycle, sessionContext) {
        val fix = recordingLocationFix
        if (fix == null || displayedLifecycle != SearchLifecycleStatus.Active || activeSearchPathId == null) {
            return@LaunchedEffect
        }

        val displayedFix = debugCurrentLocationFix ?: fix
        latestGpsLocationFix = fix
        latestLocationFix = displayedFix
        if (pendingCurrentLocationCenter) {
            centerMapOnCurrentLocation(displayedFix)
        }
        when (
            val signal = boundaryMonitor.evaluate(
                boundaries = currentAssignedBoundaries,
                fix = SearchAreaBoundaryFix(lon = fix.lon, lat = fix.lat),
                nowMs = System.currentTimeMillis()
            )
        ) {
            is SearchAreaBoundarySignal.Exited -> {
                SearchAreaBoundaryAlertNotification.showLocalExit(
                    context,
                    signal.boundary.label,
                    signal.boundary.searchAreaId
                )
                Toast.makeText(
                    context,
                    "GPS 기준 현재 위치가 ${signal.boundary.label} 경계 밖으로 표시됩니다.",
                    Toast.LENGTH_LONG
                ).show()
                boundaryAlertRecorder.outsideAssignedArea(
                    context = sessionContext.toSearchPathWriteContext(),
                    boundary = signal.boundary,
                    searchPathId = activeSearchPathId,
                    fix = fix
                )
            }

            is SearchAreaBoundarySignal.Reentered,
            null -> Unit
        }
    }

    DisposableEffect(locationUpdates, pendingCurrentLocationCenter, displayedLifecycle, activeSearchPathId) {
        if (!pendingCurrentLocationCenter ||
            (displayedLifecycle == SearchLifecycleStatus.Active && activeSearchPathId != null)
        ) {
            onDispose {}
        } else {
            val handle =
                locationUpdates.start { fix ->
                    centerMapOnCurrentLocation(fix)
                }
            onDispose {
                handle.stop()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        SearchMapScreen(
            state = displayedSearchMapState,
            mapState = policePhoneContext.toMapLibreRuntimeMapState(),
            mapViewHandle = mapViewHandle,
            onPrimaryLifecycleAction = {
                if (displayedLifecycle == SearchLifecycleStatus.Stopped && !context.hasLocationPermission()) {
                    pendingLocationPermissionAction = SearchMapLocationPermissionAction.StartSearch
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                    return@SearchMapScreen
                }
                coroutineScope.launch {
                    val now = System.currentTimeMillis()
                    when (displayedLifecycle) {
                        SearchLifecycleStatus.Stopped -> {
                            startSearch()
                        }
                        SearchLifecycleStatus.Active -> {
                            val writeContext = sessionContext.toSearchPathWriteContext()
                            val pauseResult =
                                runCatching {
                                    searchPathLocationRecorder.stop()
                                    clockSyncState.syncClockForIncident(sessionContext.incidentId, policePhoneContext)
                                    searchPathRecorder.pause(
                                        context = writeContext,
                                        searchPathId = activeSearchPathId
                                    )
                                }.getOrElse { error ->
                                    if (error is CancellationException) throw error
                                    null
                                }
                            val nextSession = recordingSession.afterPause(pauseResult, now)
                            if (nextSession.shouldCollectGps(activeSearchPathId)) {
                                searchPathLocationRecorder.start(writeContext, activeSearchPathId)
                            } else {
                                onRecordingSessionChanged(nextSession)
                                elapsedTickerNowMs = now
                            }
                            if (pauseResult !is SearchPathWriteResult.Enqueued) {
                                context.showRecordSaveFailure()
                            }
                        }
                        SearchLifecycleStatus.Paused -> {
                            clockSyncState.syncClockForIncident(sessionContext.incidentId, policePhoneContext)
                            val resumeResult =
                                searchPathRecorder.resume(
                                    context = sessionContext.toSearchPathWriteContext(),
                                    searchPathId = activeSearchPathId
                                )
                            if (resumeResult is SearchPathWriteResult.Enqueued) {
                                onRecordingSessionChanged(recordingSession.resume(now))
                                elapsedTickerNowMs = now
                            } else {
                                context.showRecordSaveFailure()
                            }
                        }
                        SearchLifecycleStatus.OpRequired -> {
                            searchMapState = loadServerStatePreservingMapContent()
                        }
                    }
                }
            },
            onStopSearch = {
                coroutineScope.launch {
                    val now = System.currentTimeMillis()
                    val pathId = activeSearchPathId
                    val writeContext = sessionContext.toSearchPathWriteContext()
                    val endResult =
                        runCatching {
                            searchPathLocationRecorder.stop()
                            clockSyncState.syncClockForIncident(sessionContext.incidentId, policePhoneContext)
                            searchPathRecorder.end(
                                context = writeContext,
                                searchPathId = pathId
                            )
                        }.getOrElse { error ->
                            if (error is CancellationException) throw error
                            null
                        }
                    when (endResult) {
                        is SearchPathWriteResult.Enqueued -> {
                            onRecordingSessionChanged(recordingSession.stop(now))
                            elapsedTickerNowMs = now
                            onSearchPathEnded(true)
                        }

                        is SearchPathWriteResult.Rejected -> {
                            onRecordingSessionChanged(recordingSession.stop(now))
                            elapsedTickerNowMs = now
                            context.showRecordSaveFailure()
                        }

                        SearchPathWriteResult.Blocked, null -> {
                            searchPathLocationRecorder.start(writeContext, pathId)
                            context.showRecordSaveFailure()
                        }
                    }
                }
            },
            onCreateMarker = {
                val currentGpsLocation = latestGpsLocationFix ?: locationUpdates.lastKnownFix()
                markerSheetState =
                    MarkerCreateSheetUiState.default()
                        .withCurrentLocation(currentGpsLocation.toMarkerLocation())
                pendingCreateCameraPhotoUri = null
                markerSheetOpen = true
            },
            onOpenIncidentInfo = { navController.navigateToIncidentTopLevel(PolicePhoneRoute.IncidentHome) },
            onOpenWorkStatus = { navController.navigateToIncidentTopLevel(PolicePhoneRoute.WorkStatus) },
            onOpenHandover = { openHandoverFromSearchMap() },
            onOpenBlockedOutbox = onOpenBlockedOutbox,
            onDismissIncidentAlert = {
                searchMapState = searchMapState.copy(incidentAlert = null)
            },
            onOpenIncidentAlertMarker = { markerId ->
                searchMapState = searchMapState.withFocusedMarker(markerId)
                navController.navigateToSingleTop(SearchMapDeepLink.markerFocusRoute(markerId))
            },
            onOpenFocusedMarkerDetail = { markerId ->
                markerDetailModalId = markerId
            },
            onCenterCurrentLocation = {
                if (context.hasLocationPermission()) {
                    requestCurrentLocationCenter()
                } else {
                    pendingLocationPermissionAction = SearchMapLocationPermissionAction.CenterMap
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            },
            onViewportBoundsChanged = { bounds ->
                sessionContext.incidentId?.takeIf(String::isNotBlank)?.let { incidentId ->
                    onViewportBoundsChanged(incidentId, bounds)
                }
            },
            onMapPointClick = { _, _ -> false },
            onFocusSearchArea = { kind, overlayId ->
                searchMapState = searchMapState.centerOnSearchLayer(kind, overlayId)
            },
            onToggleBottomPanel = { bottomPanelExpanded = !bottomPanelExpanded }
        )
        markerDetailModalId?.let { markerId ->
            val markerDetailInitialState = remember(searchMapState.layers, markerId) {
                searchMapState.markerDetailLoadingState(markerId)
            }
            MarkerDetailModal(
                incidentSessionState = incidentSessionState,
                navController = navController,
                markerId = markerId,
                initialLoadingState = markerDetailInitialState,
                clockSyncState = clockSyncState,
                onDismiss = { markerDetailModalId = null }
            )
        }
        if (markerSheetOpen) {
            MarkerCreateBottomSheet(
                state = markerSheetState.copy(unsavedPhotoCount = unsavedCreatePhotos.size),
                onDismiss = ::requestMarkerSheetDismiss,
                onSelectMarkerType = { type ->
                    markerSheetState =
                        markerSheetState.copy(
                            selectedType = type,
                            supportRequestType =
                            if (type == MarkerType.SUPPORT_REQUEST) {
                                markerSheetState.supportRequestType
                            } else {
                                null
                            }
                        )
                },
                onSelectSupportRequestType = { type ->
                    markerSheetState = markerSheetState.copy(supportRequestType = type)
                },
                onMemoChange = { memo ->
                    markerSheetState = markerSheetState.copy(memo = memo)
                },
                onAdjustLocation = {
                    markerSheetState =
                        markerSheetState.withManualLocation(displayedSearchMapState.markerCreationLocation())
                },
                onSave = {
                    coroutineScope.launch {
                        markerSheetState = markerSheetState.copy(saveStatus = MarkerSaveStatus.Saving)
                        val result =
                            markerRecorder.createMarker(
                                context = sessionContext.toMarkerWriteContext(),
                                input = markerSheetState.toMarkerUpsertInput()
                            )
                        when (result) {
                            MarkerWriteResult.Blocked, is MarkerWriteResult.Rejected -> {
                                markerSheetState = markerSheetState.copy(saveStatus = result.toMarkerSaveStatus())
                            }
                            is MarkerWriteResult.Enqueued -> {
                                immediateOutboxReplay.flushPendingIfReady(
                                    incidentId = sessionContext.incidentId,
                                    policePhoneId = sessionContext.policePhoneId
                                )
                                markerSheetState = markerSheetState.copy(saveStatus = MarkerSaveStatus.PendingSync)
                                markerSheetOpen = false
                                searchMapState = loadServerStatePreservingMapContent()
                            }
                        }
                    }
                },
                onCapturePhoto = {
                    context.createMarkerPhotoCaptureUri(markerSheetState.draftMarkerId)?.let { uri ->
                        pendingCreateCameraPhotoUri = uri
                        createPhotoCapture.launch(uri)
                    }
                },
                onPickPhoto = {
                    createPhotoPicker.launch("image/*")
                },
                onImportUnsavedPhotos = {
                    val draft = markerSheetState
                    val uploads = unsavedCreatePhotos.take(draft.maxPhotoCount - draft.photos.size)
                    coroutineScope.launch {
                        uploads.forEach { upload -> restartCreatePhotoUpload(upload.uploadId, draft.draftMarkerId) }
                    }
                },
                onRetryPhoto = { photo ->
                    coroutineScope.launch { restartCreatePhotoUpload(photo.localId, markerSheetState.draftMarkerId) }
                }
            )
        }
        if (showMarkerDiscardConfirm) {
            ConfirmLeaveDialog(
                title = "작성 중인 마커를 폐기할까요?",
                body = "저장하지 않은 마커 내용과 첨부 대기 사진은 사라집니다.",
                dismissText = "계속 작성",
                confirmText = "폐기",
                onDismiss = { showMarkerDiscardConfirm = false },
                onConfirm = {
                    showMarkerDiscardConfirm = false
                    markerSheetOpen = false
                    pendingCreateCameraPhotoUri = null
                    coroutineScope.launch { photoUploadStore.discardCreatePhotos(markerSheetState.draftMarkerId) }
                }
            )
        }
        if (showOtherIncidentDuty) {
            ConfirmLeaveDialog(
                title = "다른 사건에서 근무 중입니다",
                body = "먼저 그 사건의 인수인계 화면에서 근무를 종료한 뒤 수색을 시작해 주세요.",
                dismissText = "닫기",
                confirmText = "사건 선택",
                confirmVariant = PoliButtonVariant.Primary,
                onDismiss = { showOtherIncidentDuty = false },
                onConfirm = {
                    showOtherIncidentDuty = false
                    navController.navigateToIncidentListRoot()
                }
            )
        }
        if (showSearchLeaveConfirm) {
            ConfirmLeaveDialog(
                title = "사건 선택으로 이동할까요?",
                body = "현재 수색 기록 상태는 유지됩니다. 종료하려면 지도에서 수색 종료를 눌러야 합니다.",
                dismissText = "지도에 머무르기",
                confirmText = "사건 선택",
                confirmVariant = PoliButtonVariant.Primary,
                onDismiss = { showSearchLeaveConfirm = false },
                onConfirm = {
                    showSearchLeaveConfirm = false
                    navController.navigateToIncidentListRoot()
                }
            )
        }
    }
}

@Composable
private fun MarkerDetailModal(
    incidentSessionState: IncidentSessionState,
    navController: NavHostController,
    markerId: String,
    initialLoadingState: MarkerDetailUiState? = null,
    clockSyncState: ClockSyncState,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = PoliDimens.Space3, vertical = PoliDimens.Space5),
            shape = MaterialTheme.shapes.large,
            tonalElevation = 6.dp
        ) {
            MarkerDetailRoute(
                incidentSessionState = incidentSessionState,
                navController = navController,
                markerId = markerId,
                initialLoadingState = initialLoadingState,
                clockSyncState = clockSyncState,
                onClose = onDismiss,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun MarkerDetailRoute(
    incidentSessionState: IncidentSessionState,
    navController: NavHostController,
    markerId: String?,
    initialLoadingState: MarkerDetailUiState? = null,
    clockSyncState: ClockSyncState,
    onClose: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val incidentContext = incidentSessionState.incidentContext
    val policePhoneContext = incidentSessionState.policePhoneContext
    val sessionContext = incidentContext.toMarkerDetailSessionContext(policePhoneContext, markerId)
    val context = LocalContext.current.applicationContext
    val database = remember(context) { SuriMapDatabaseProvider.database(context) }
    val outboxReplayScheduler = remember(context) {
        OutboxReplayScheduler(WorkManager.getInstance(context))
    }
    val apiBaseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL
    val accessTokenProvider = policePhoneContext.accessTokenProvider()
    val syncClient =
        remember(database, outboxReplayScheduler, apiBaseUrl) {
            SchedulingSyncClient(
                delegate = RoomSyncClient(database),
                scheduleReplay = outboxReplayScheduler::schedule,
                apiBaseUrl = apiBaseUrl
            )
        }
    val markerRecorder = remember(syncClient, clockSyncState) {
        MarkerLocalRecorder(
            syncClient = syncClient,
            clockOffsetMs = clockSyncState::clockOffsetMs,
            clockSyncedAt = clockSyncState::clockSyncedAt
        )
    }
    val photoUploadStore = remember(context) { MarkerPhotoUploadStore(context) }
    val photoUploadScheduler = remember(context) { MarkerPhotoUploadScheduler(WorkManager.getInstance(context)) }
    val loader =
        remember(apiBaseUrl, policePhoneContext?.accessToken, database) {
            MarkerDetailStateLoader(
                responseCache = RoomSearchMapResponseCache(database),
                localMarkerDao = database.localMarkerDao(),
                markerRead = { query ->
                    MarkerRepository(
                        apiClient = SuriMapApiClient(baseUrl = apiBaseUrl),
                        accessTokenProvider = accessTokenProvider
                    ).listMarkers(query)
                }
            )
        }
    val coroutineScope = rememberCoroutineScope()
    val loadingState =
        remember(markerId, initialLoadingState) {
            initialLoadingState ?: MarkerDetailUiState.loading(markerId ?: "marker-id-missing")
        }
    var markerDetailState by remember(markerId) {
        mutableStateOf(loadingState)
    }
    // 화면을 회전해도 마지막 수정이나 삭제 요청의 상태를 이어서 보여 준다.
    var mutationOutboxId by rememberSaveable(markerId) { mutableStateOf<String?>(null) }
    val observedMutation by remember(database, mutationOutboxId) {
        mutationOutboxId?.let(database.outboxDao()::observeMarkerSaveStatus) ?: flowOf(null)
    }.collectAsState(initial = null)
    val mutationSyncStatus =
        mutationOutboxId?.let { outboxId ->
            observedMutation?.takeIf { (observedId, _) -> observedId == outboxId }?.second
                ?: MarkerSaveStatus.PendingSync
        }
    val photoUploads by remember(photoUploadStore, markerId, sessionContext.accountId) {
        photoUploadStore.observe(
            markerId = markerId.orEmpty(),
            accountId = sessionContext.accountId.orEmpty(),
            purpose = MarkerPhotoUploadPurpose.ATTACH
        )
    }.collectAsState(initial = emptyList())
    var pendingCameraPhotoUri by remember(markerId) { mutableStateOf<Uri?>(null) }
    fun beginPhotoUpload(uri: Uri) {
        val current = markerDetailState
        if (!current.canEdit) {
            return
        }
        coroutineScope.launch {
            val upload =
                context.markerPhotoUploadPayload(markerId = current.markerId, uri = uri)?.let { payload ->
                    photoUploadStore.save(
                        context = sessionContext.toMarkerWriteContext(),
                        purpose = MarkerPhotoUploadPurpose.ATTACH,
                        payload = payload
                    )
                }
            if (upload == null) {
                context.showMarkerPhotoSaveFailure()
                return@launch
            }
            try {
                clockSyncState.syncClockForIncident(sessionContext.incidentId, policePhoneContext)
            } finally {
                photoUploadScheduler.schedule(upload.uploadId, apiBaseUrl)
            }
        }
    }
    val photoPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let { selected -> beginPhotoUpload(selected) }
        }
    val photoCapture =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
            val capturedUri = pendingCameraPhotoUri
            pendingCameraPhotoUri = null
            if (capturedUri != null && (captured || context.hasReadableMarkerPhoto(capturedUri))) {
                beginPhotoUpload(capturedUri)
            }
        }

    LaunchedEffect(
        sessionContext.incidentId,
        sessionContext.policePhoneId,
        policePhoneContext?.apiBaseUrl,
        policePhoneContext?.accessToken
    ) {
        clockSyncState.syncClockForIncident(sessionContext.incidentId, policePhoneContext)
    }
    LaunchedEffect(loader, sessionContext, loadingState) {
        markerDetailState = loadingState
        val localState = loader.cached(sessionContext) ?: loadingState
        markerDetailState = localState
        val loaded = loader.load(sessionContext)
        // 서버 응답을 기다리는 동안 사용자가 고친 메모는 남긴다.
        markerDetailState = if (markerDetailState == localState) loaded else markerDetailState.refreshedWith(loaded)
    }

    fun refreshAfterAck() {
        coroutineScope.launch {
            val loaded = loader.load(sessionContext)
            markerDetailState = markerDetailState.refreshedWith(loaded)
        }
    }
    val attachedPhotoIds =
        photoUploads
            .filter { it.outboxStatus?.toMarkerSaveStatus() == MarkerSaveStatus.Synced }
            .mapNotNull { it.upload.photoId }
    LaunchedEffect(attachedPhotoIds, markerDetailState.loading) {
        val shownPhotoIds = markerDetailState.photos.map { it.photoId }
        if (!markerDetailState.loading && !shownPhotoIds.containsAll(attachedPhotoIds)) {
            refreshAfterAck()
        }
    }
    LaunchedEffect(mutationOutboxId, mutationSyncStatus, markerDetailState.loading) {
        if (!markerDetailState.loading && mutationSyncStatus == MarkerSaveStatus.Synced) {
            refreshAfterAck()
        }
    }

    fun showMutationResult(result: MarkerWriteResult) {
        when (result) {
            MarkerWriteResult.Blocked -> {
                markerDetailState = markerDetailState.copy(mutationStatus = result.toMarkerSaveStatus())
            }
            is MarkerWriteResult.Rejected -> {
                mutationOutboxId = result.failedOutboxId
                markerDetailState = markerDetailState.copy(mutationStatus = result.toMarkerSaveStatus())
            }
            is MarkerWriteResult.Enqueued -> {
                mutationOutboxId = result.outboxId
                markerDetailState = markerDetailState.copy(mutationStatus = MarkerSaveStatus.Editing)
            }
        }
    }

    MarkerDetailScreen(
        state =
        if (markerDetailState.loading) {
            markerDetailState
        } else {
            markerDetailState.copy(
                photos = photoUploads.toDetailPhotoUiStates(markerDetailState.photos),
                mutationStatus =
                markerDetailState.mutationStatus.takeIf { it != MarkerSaveStatus.Editing }
                    ?: mutationSyncStatus
                    ?: MarkerSaveStatus.Editing
            )
        },
        onBack = onClose ?: { navController.navigateBackToParentRoute(PolicePhoneRoute.SearchMap) },
        onMemoChange = { memo ->
            if (markerDetailState.canEdit) {
                if (
                    mutationSyncStatus in
                    setOf(MarkerSaveStatus.Synced, MarkerSaveStatus.FinalError, MarkerSaveStatus.IncidentClosed)
                ) {
                    mutationOutboxId = null
                }
                markerDetailState = markerDetailState.copy(memo = memo, mutationStatus = MarkerSaveStatus.Editing)
            }
        },
        onSave = {
            val current = markerDetailState
            coroutineScope.launch {
                markerDetailState = current.copy(mutationStatus = MarkerSaveStatus.Saving)
                showMutationResult(
                    markerRecorder.updateMarker(
                        context = sessionContext.toMarkerWriteContext(),
                        markerId = current.markerId,
                        version = current.version,
                        input = markerDetailState.toMarkerUpsertInput()
                    )
                )
            }
        },
        onRequestDelete = {
            if (markerDetailState.canDelete) {
                markerDetailState = markerDetailState.copy(showDeleteConfirm = true)
            }
        },
        onDismissDelete = {
            markerDetailState = markerDetailState.copy(showDeleteConfirm = false)
        },
        onConfirmDelete = {
            val current = markerDetailState.copy(showDeleteConfirm = false)
            coroutineScope.launch {
                markerDetailState = current.copy(mutationStatus = MarkerSaveStatus.Saving)
                showMutationResult(
                    markerRecorder.deleteMarker(
                        context = sessionContext.toMarkerWriteContext(),
                        markerId = current.markerId,
                        version = current.version,
                        reason = "field_deleted"
                    )
                )
            }
        },
        onCapturePhoto = {
            context.createMarkerPhotoCaptureUri(markerDetailState.markerId)?.let { uri ->
                pendingCameraPhotoUri = uri
                photoCapture.launch(uri)
            }
        },
        onPickPhoto = {
            photoPicker.launch("image/*")
        },
        onRetryPhoto = { photo ->
            val uploadId = photo.uploadId
            val opId = sessionContext.opId
            if (uploadId == null || opId == null) {
                photoPicker.launch("image/*")
            } else {
                coroutineScope.launch {
                    photoUploadStore.restart(uploadId, markerDetailState.markerId, opId)
                    photoUploadScheduler.schedule(uploadId, apiBaseUrl)
                }
            }
        },
        onOpenPhoto = { photo ->
            context.openMarkerPhoto(photo.viewUrl)
        },
        closeLabel = if (onClose != null) "닫기" else "목록으로",
        modalPresentation = onClose != null,
        modifier = modifier
    )
}

@Composable
private fun IncidentHomeRoute(incidentSessionState: IncidentSessionState, navController: NavHostController) {
    val incidentContext = incidentSessionState.incidentContext
    val policePhoneContext = incidentSessionState.policePhoneContext
    val sessionContext = incidentContext.toSearchMapSessionContext(policePhoneContext)
    val context = LocalContext.current.applicationContext
    val database = remember(context) { SuriMapDatabaseProvider.database(context) }
    val offlinePackageInstallationDao = remember(database) { database.offlinePackageInstallationDao() }
    val outboxDao = remember(database) { database.outboxDao() }
    val accessTokenProvider = policePhoneContext.accessTokenProvider()
    val apiBaseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL
    val loader =
        remember(
            sessionContext.incidentId,
            sessionContext.currentOpId,
            sessionContext.policePhoneId,
            sessionContext.accountId,
            apiBaseUrl,
            policePhoneContext?.accessToken,
            outboxDao
        ) {
            SearchMapStateLoader(
                incidentDetail = { incidentId ->
                    IncidentReadRepository(
                        apiClient = SuriMapApiClient(baseUrl = apiBaseUrl),
                        accessTokenProvider = accessTokenProvider
                    ).detail(incidentId)
                },
                overallSearchArea = { incidentId ->
                    SearchAreaReadRepository(
                        apiClient = SuriMapApiClient(baseUrl = apiBaseUrl),
                        accessTokenProvider = accessTokenProvider
                    ).activeOverall(incidentId)
                },
                opSearchAreas = { incidentId, opId ->
                    SearchAreaReadRepository(
                        apiClient = SuriMapApiClient(baseUrl = apiBaseUrl),
                        accessTokenProvider = accessTokenProvider
                    ).list(incidentId = incidentId, opId = opId, status = "ACTIVE")
                },
                searchPaths = {
                    com.surimap.core.network.SuriMapApiResponse(statusCode = 404, body = null, errorCode = null)
                },
                liveMarkers = {
                    com.surimap.core.network.SuriMapApiResponse(statusCode = 404, body = null, errorCode = null)
                },
                initialMarkers = { _, _ ->
                    com.surimap.core.network.SuriMapApiResponse(statusCode = 404, body = null, errorCode = null)
                },
                outboxSummary = outboxDao::statusSummary
            )
        }
    val offlinePackageInstallation by remember(
        sessionContext.incidentId,
        sessionContext.policePhoneId,
        offlinePackageInstallationDao
    ) {
        val incidentId = sessionContext.incidentId?.takeIf(String::isNotBlank)
        val policePhoneId = sessionContext.policePhoneId?.takeIf(String::isNotBlank)
        if (incidentId == null || policePhoneId == null) {
            flowOf<OfflinePackageInstallationEntity?>(null)
        } else {
            offlinePackageInstallationDao.observe(incidentId = incidentId, policePhoneId = policePhoneId)
        }
    }.collectAsState(initial = null)
    val outboxSummary by remember(
        sessionContext.incidentId,
        sessionContext.policePhoneId,
        sessionContext.accountId,
        outboxDao
    ) {
        val incidentId = sessionContext.incidentId?.takeIf(String::isNotBlank)
        val policePhoneId = sessionContext.policePhoneId?.takeIf(String::isNotBlank)
        if (incidentId == null || policePhoneId == null) {
            flowOf(null)
        } else {
            outboxDao.observeStatusSummary(incidentId, policePhoneId, sessionContext.accountId)
        }
    }.collectAsState(initial = null)
    var refreshNonce by remember { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var mapState by remember(sessionContext) {
        mutableStateOf(loader.fallbackForRemember(sessionContext))
    }

    LaunchedEffect(loader, sessionContext, refreshNonce) {
        refreshing = true
        mapState = loader.load(sessionContext)
        refreshing = false
    }

    IncidentHomeScreen(
        state =
        mapState.toIncidentHomeUiState(
            installation = offlinePackageInstallation,
            pendingOutboxCount = outboxSummary?.normalUnsentCount ?: mapState.unsentCount,
            blockedOutboxCount = outboxSummary?.finalFailedCount ?: mapState.blockedOutboxCount,
            refreshing = refreshing
        ),
        onOpenSearchMap = { navController.navigateToIncidentTopLevel(PolicePhoneRoute.SearchMap) },
        onOpenMapData = { navController.navigateToIncidentContextRoute(PolicePhoneRoute.OfflinePackage) },
        onOpenBlockedOutbox = { navController.navigateToIncidentTopLevel(PolicePhoneRoute.BlockedOutbox) },
        onRefresh = { refreshNonce += 1 }
    )
}

@Composable
private fun OfflinePackageRoute(
    incidentSessionState: IncidentSessionState,
    navController: NavHostController,
    clockSyncState: ClockSyncState
) {
    val incidentContext = incidentSessionState.incidentContext
    val policePhoneContext = incidentSessionState.policePhoneContext
    val context = LocalContext.current.applicationContext
    val database = remember(context) { SuriMapDatabaseProvider.database(context) }
    val offlinePackageInstallationDao = remember(database) { database.offlinePackageInstallationDao() }
    val offlinePackageItemStatusDao = remember(database) { database.offlinePackageItemStatusDao() }
    val offlinePackageDownloadScheduler = remember(context) {
        OfflinePackageDownloadScheduler(WorkManager.getInstance(context))
    }
    val installationRefreshSignal by remember(
        incidentContext?.incidentId,
        policePhoneContext?.policePhoneId,
        offlinePackageInstallationDao
    ) {
        if (incidentContext == null || policePhoneContext == null) {
            flowOf<OfflinePackageInstallationEntity?>(null)
        } else {
            offlinePackageInstallationDao.observe(
                incidentId = incidentContext.incidentId,
                policePhoneId = policePhoneContext.policePhoneId
            )
        }
    }.collectAsState(initial = null)
    val accessTokenProvider = remember(context) { EntryCheckAccessTokenProvider(context) }
    LaunchedEffect(
        incidentContext?.incidentId,
        policePhoneContext?.policePhoneId,
        policePhoneContext?.apiBaseUrl,
        policePhoneContext?.accessToken
    ) {
        clockSyncState.syncClockForIncident(incidentContext?.incidentId, policePhoneContext)
    }
    val loader =
        remember(
            incidentContext?.incidentId,
            policePhoneContext?.policePhoneId,
            policePhoneContext?.apiBaseUrl,
            policePhoneContext?.accessToken,
            offlinePackageInstallationDao,
            offlinePackageItemStatusDao,
            offlinePackageDownloadScheduler
        ) {
            if (incidentContext == null || policePhoneContext == null) {
                null
            } else {
                OfflinePackageStateLoader(
                    repository =
                    OfflinePackageRepository(
                        apiClient = slowManifestApiClient(policePhoneContext.apiBaseUrl),
                        accessTokenProvider = accessTokenProvider
                    ),
                    incidentId = incidentContext.incidentId,
                    policePhoneId = policePhoneContext.policePhoneId,
                    localInstallationStatus = {
                        offlinePackageInstallationDao.find(
                            incidentId = incidentContext.incidentId,
                            policePhoneId = policePhoneContext.policePhoneId
                        )?.toOfflinePackageInstallationStatus()
                    },
                    localPackageItems = { manifestId ->
                        offlinePackageItemStatusDao.findByManifest(
                            incidentId = incidentContext.incidentId,
                            policePhoneId = policePhoneContext.policePhoneId,
                            manifestId = manifestId
                        ).map(OfflinePackageItemStatusEntity::toOfflinePackageItemStatus)
                    },
                    onDownloadPlanAvailable = { plan ->
                        val existing = offlinePackageItemStatusDao.findByManifest(
                            incidentId = incidentContext.incidentId,
                            policePhoneId = policePhoneContext.policePhoneId,
                            manifestId = plan.manifestId
                        )
                        if (existing.isEmpty()) {
                            val updatedAt = System.currentTimeMillis()
                            offlinePackageItemStatusDao.upsertAll(
                                plan.initialItemStatuses(
                                    incidentId = incidentContext.incidentId,
                                    policePhoneId = policePhoneContext.policePhoneId
                                ).map { status -> status.toOfflinePackageItemStatusEntity(updatedAt) }
                            )
                        }
                        offlinePackageDownloadScheduler.schedule(
                            offlinePackageDownloadRequest(
                                incidentContext.incidentId,
                                policePhoneContext,
                                clockSyncState
                            )
                        )
                    }
                )
            }
        }
    val fallbackIncidentTitle = incidentContext?.incidentId ?: "선택한 사건"
    var retryNonce by remember { mutableStateOf(0) }
    var state by remember {
        mutableStateOf(OfflinePackageUiState.loading(incidentTitle = fallbackIncidentTitle))
    }

    LaunchedEffect(loader, fallbackIncidentTitle, retryNonce, installationRefreshSignal) {
        state = OfflinePackageUiState.loading(incidentTitle = fallbackIncidentTitle)
        state =
            withContext(Dispatchers.IO) { loader?.load() }
                ?: OfflinePackageUiState.permissionDenied(incidentTitle = fallbackIncidentTitle)
    }

    OfflinePackageScreen(
        state = state,
        incidentScreensOpen = incidentSessionState.screensOpen,
        onBack = {
            if (incidentSessionState.screensOpen) {
                navController.navigateToIncidentHomeRoot()
            } else {
                navController.navigateToIncidentListRoot()
            }
        },
        onOpenSearchMap = { navController.navigateToIncidentTopLevel(PolicePhoneRoute.SearchMap) },
        onRetryFailedItems = {
            if (incidentContext != null && policePhoneContext != null) {
                offlinePackageDownloadScheduler.restart(
                    offlinePackageDownloadRequest(incidentContext.incidentId, policePhoneContext, clockSyncState)
                )
            }
            retryNonce += 1
        },
        onRefresh = { retryNonce += 1 }
    )
    UnsentOutboxReplayEffect(
        incidentId = incidentContext?.incidentId,
        policePhoneId = policePhoneContext?.policePhoneId,
        apiBaseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL,
        outboxDao = remember(database) { database.outboxDao() },
        scheduleReplay = remember(context) { OutboxReplayScheduler(WorkManager.getInstance(context)) }::schedule
    )
}

@Composable
private fun AuthBootstrapRoute(
    onlineCheckEnabled: Boolean,
    incidentSessionState: IncidentSessionState,
    navController: NavHostController,
    assignmentRefreshNonce: Int,
    initialOidcSession: OidcLoginSession?,
    loginNotice: String?,
    onLoggedIn: (OidcLoginSession) -> Unit,
    onSessionRefreshed: (previousAuthStateJson: String, OidcLoginSession) -> Unit,
    onSessionRejected: () -> Unit,
    logOutAccount: () -> KeycloakLogoutRequest,
    pendingKeycloakLogout: KeycloakLogoutRequest?,
    onKeycloakLogoutStarted: () -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val managedConfigurationReader = remember(appContext) {
        AndroidManagedConfigurationReader(context = appContext)
    }
    var oidcSession by remember(initialOidcSession) { mutableStateOf(initialOidcSession) }
    var retryNonce by remember { mutableStateOf(0) }
    val oidcLoginClient = remember(appContext) { AndroidOidcLoginClient(appContext) }
    val coroutineScope = rememberCoroutineScope()
    val oidcLoginLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            Log.d(
                AUTH_BOOTSTRAP_LOG_TAG,
                "login activity resultCode=${result.resultCode} hasData=${result.data != null} data=${result.data?.dataString}"
            )
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                coroutineScope.launch {
                    val completedSession = oidcLoginClient.completeLogin(result.data!!)
                    oidcSession = completedSession
                    if (completedSession == null) onSessionRejected() else onLoggedIn(completedSession)
                    retryNonce += 1
                }
            } else {
                Log.w(AUTH_BOOTSTRAP_LOG_TAG, "login activity returned without a usable response")
            }
        }
    val switchAccountLogin = {
        oidcLoginLauncher.launch(
            oidcLoginClient.createAuthorizationIntent(
                apiBaseUrl = managedConfigurationReader.read().apiBaseUrl,
                toolbarColor = PoliPrimary.toArgb(),
                navigationBarColor = PoliBgBase.toArgb(),
                forceLogin = true
            )
        )
    }
    val oidcEndSessionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
            keycloakLogoutClosed(openLogin = switchAccountLogin)
        )
    val openKeycloakLogoutThenLogin = { request: KeycloakLogoutRequest ->
        openKeycloakLogout(
            launch = {
                oidcEndSessionLauncher.launch(
                    oidcLoginClient.createEndSessionIntent(
                        apiBaseUrl = managedConfigurationReader.read().apiBaseUrl,
                        idTokenHint = request.idTokenHint,
                        toolbarColor = PoliPrimary.toArgb(),
                        navigationBarColor = PoliBgBase.toArgb()
                    )
                )
            },
            openLogin = switchAccountLogin
        )
    }
    DisposableEffect(oidcLoginClient) {
        onDispose { oidcLoginClient.dispose() }
    }
    LaunchedEffect(pendingKeycloakLogout) {
        val request = pendingKeycloakLogout ?: return@LaunchedEffect
        onKeycloakLogoutStarted()
        openKeycloakLogoutThenLogin(request)
    }
    var state by remember {
        mutableStateOf(AuthBootstrapUiState.checking(apiBaseUrl = BuildConfig.SURI_MAP_API_BASE_URL))
    }
    var refreshing by remember { mutableStateOf(false) }

    LaunchedEffect(retryNonce, assignmentRefreshNonce, onlineCheckEnabled) {
        if (!onlineCheckEnabled) {
            return@LaunchedEffect
        }
        refreshing = true
        try {
            val config = managedConfigurationReader.read()
            val restoredSession = oidcSession
            val refreshResult =
                refreshOidcSessionBeforeBootstrap(restoredSession, oidcLoginClient::refresh)
            val sessionDecision =
                restoredSession?.let { decideBootstrapOidcSession(it, refreshResult) }
            val sessionForBootstrap = sessionDecision?.session
            if (sessionDecision?.endsRestoredSession == true) {
                startFcmLogoutCleanup(
                    application = appContext as SuriMapApplication,
                    apiBaseUrl = config.apiBaseUrl,
                    policePhoneId = config.policePhoneId.orEmpty(),
                    accessToken = { restoredSession?.accessToken }
                )
            }
            if (restoredSession != null && sessionDecision?.replaceStoredSession == true) {
                oidcSession = sessionForBootstrap
                if (sessionForBootstrap == null) {
                    onSessionRejected()
                } else {
                    onSessionRefreshed(restoredSession.authStateJson, sessionForBootstrap)
                }
            }
            val bootstrapCoordinator =
                AuthBootstrapCoordinator(
                    managedConfigurationReader = managedConfigurationReader,
                    environmentCheck =
                    AuthBootstrapEnvironmentCheck { checkedConfig ->
                        NetworkAuthBootstrapEnvironmentCheck(
                            apiClient = SuriMapApiClient(baseUrl = checkedConfig.apiBaseUrl)
                        ).verify(checkedConfig)
                    },
                    serverCheck =
                    AuthBootstrapServerCheck { checkedConfig ->
                        NetworkPolicePhoneBootstrapServerCheck(
                            apiClient = SuriMapApiClient(baseUrl = checkedConfig.apiBaseUrl),
                            accessTokenProvider = { sessionForBootstrap?.accessToken }
                        ).verify(checkedConfig)
                    }
                )
            state = AuthBootstrapUiState.checking(apiBaseUrl = config.apiBaseUrl)
            val outcome = bootstrapCoordinator.check(config)
            state = AuthBootstrapUiState.fromOutcome(outcome = outcome, apiBaseUrl = config.apiBaseUrl)
            if (outcome is AuthBootstrapOutcome.Ready && state.shouldEnterIncidentList) {
                incidentSessionState.activatePolicePhoneContext(
                    config.toPolicePhoneContext(outcome, sessionForBootstrap)
                )
                navController.navigate(PolicePhoneRoute.IncidentList.route) {
                    popUpTo(PolicePhoneRoute.AuthBootstrap.route) {
                        inclusive = true
                    }
                    launchSingleTop = true
                }
            }
        } finally {
            refreshing = false
        }
    }

    AuthBootstrapScreen(
        state = state,
        onRetry = {
            if (state.requiresAuthentication) {
                oidcLoginLauncher.launch(
                    oidcLoginClient.createAuthorizationIntent(
                        apiBaseUrl = managedConfigurationReader.read().apiBaseUrl,
                        toolbarColor = PoliPrimary.toArgb(),
                        navigationBarColor = PoliBgBase.toArgb()
                    )
                )
            } else {
                retryNonce += 1
            }
        },
        onSwitchAccount = {
            // 연결 해제 결과를 기다리지 않고 로그아웃을 이어 간다. 요청이 실패해도 로그아웃은 끝난다.
            val request = logOutAccount()
            oidcSession = null
            openKeycloakLogoutThenLogin(request)
        },
        onRefresh = { retryNonce += 1 },
        refreshing = refreshing,
        loginNotice = loginNotice,
        onExit = {
            context.findActivity()?.finish()
        }
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun IncidentListRoute(
    incidentSessionState: IncidentSessionState,
    navController: NavHostController,
    incidentClosed: IncidentClosedOverlayState?,
    clockSyncState: ClockSyncState,
    assignmentRefreshNonce: Int,
    onClearClosedOverlay: () -> Unit,
    onLogout: () -> Unit
) {
    val policePhoneContext = incidentSessionState.policePhoneContext
    val policePhoneLabel = policePhoneContext?.policePhoneId ?: "관리 폴리폰"
    val signedInAccount = remember(policePhoneContext?.idToken) {
        SignedInAccountUiModel.fromIdToken(policePhoneContext?.idToken)
    }
    val currentOnLogout by rememberUpdatedState(onLogout)
    val accountMenu = remember { AccountMenuState(onLogout = { currentOnLogout() }) }
    val context = LocalContext.current.applicationContext
    val accessTokenProvider = remember(context) { EntryCheckAccessTokenProvider(context) }
    val database = remember(context) { SuriMapDatabaseProvider.database(context) }
    val incidentSummaryStore = remember(database) {
        RoomIncidentSummaryStore(database.incidentSummaryDao())
    }
    val offlinePackageInstallationDao = remember(database) { database.offlinePackageInstallationDao() }
    val offlinePackageRepository =
        remember(policePhoneContext?.apiBaseUrl, policePhoneContext?.accessToken) {
            OfflinePackageRepository(
                apiClient =
                SuriMapApiClient(
                    baseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL
                ),
                accessTokenProvider = accessTokenProvider
            )
        }
    val coroutineScope = rememberCoroutineScope()
    val loader =
        remember(
            policePhoneContext?.apiBaseUrl,
            policePhoneContext?.accessToken,
            policePhoneContext?.accountId,
            policePhoneContext?.policePhoneId,
            policePhoneLabel,
            incidentSummaryStore,
            offlinePackageInstallationDao,
            offlinePackageRepository
        ) {
            IncidentListStateLoader(
                repository =
                IncidentReadRepository(
                    apiClient =
                    SuriMapApiClient(
                        baseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL
                    ),
                    accessTokenProvider = accessTokenProvider
                ),
                policePhoneLabel = policePhoneLabel,
                accountId = policePhoneContext?.accountId,
                cachedIncidents = incidentSummaryStore::findByAccountId,
                replaceCachedIncidents = incidentSummaryStore::replaceForAccount,
                operationalPeriods = { incidentId ->
                    OperationalPeriodReadRepository(
                        apiClient =
                        SuriMapApiClient(
                            baseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL
                        ),
                        accessTokenProvider = accessTokenProvider
                    ).list(incidentId)
                },
                packageStatus = { incidentId ->
                    resolveIncidentPackageStatus(
                        incidentId = incidentId,
                        policePhoneId = policePhoneContext?.policePhoneId,
                        installationDao = offlinePackageInstallationDao,
                        repository = offlinePackageRepository
                    )
                },
                localPackageStatus = { incidentId ->
                    localIncidentPackageStatus(
                        incidentId = incidentId,
                        policePhoneId = policePhoneContext?.policePhoneId,
                        installationDao = offlinePackageInstallationDao
                    )
                }
            )
        }
    val contextResolver = rememberIncidentSessionContextResolver(policePhoneContext, accessTokenProvider)
    var manualRefreshNonce by remember { mutableStateOf(0) }
    var state by remember {
        mutableStateOf(IncidentListUiState.loading(policePhoneLabel = policePhoneLabel))
    }

    LaunchedEffect(assignmentRefreshNonce, manualRefreshNonce, incidentClosed, loader, policePhoneLabel) {
        state = IncidentListUiState.loading(policePhoneLabel = policePhoneLabel)
        state = withContext(Dispatchers.IO) { loader.load() }.copy(showClosedDialog = incidentClosed != null)
        if (state.shouldClearIncidentContext || incidentClosed != null) {
            incidentSessionState.clearIncidentContext()
        }
    }

    IncidentListScreen(
        state = state,
        signedInAccount = signedInAccount,
        accountMenu = accountMenu,
        onOpenIncident = { incident ->
            incidentSessionState.selectIncident(incident.toIncidentContext())
            navController.navigateToIncidentTopLevel(PolicePhoneRoute.SearchMap)
        },
        onOpenOfflinePackage = { incident ->
            coroutineScope.launch {
                activateIncident(incident, policePhoneContext, contextResolver, incidentSessionState)
                navController.navigateToOfflinePackagePreparation()
            }
        },
        onRefresh = { manualRefreshNonce += 1 },
        onDismissClosedDialog = {
            onClearClosedOverlay()
            incidentSessionState.clearIncidentContext()
        }
    )
}

private suspend fun activateIncident(
    incident: AssignedIncidentUiModel,
    policePhoneContext: PolicePhoneContext?,
    contextResolver: IncidentSessionContextResolver,
    incidentSessionState: IncidentSessionState
) {
    incidentSessionState.activateIncidentContext(
        withContext(Dispatchers.IO) {
            contextResolver.resolve(
                incident = incident,
                policePhoneId = policePhoneContext?.policePhoneId,
                accountId = policePhoneContext?.accountId
            )
        }
    )
}

private fun ManagedPolicePhoneConfig.toPolicePhoneContext(
    outcome: AuthBootstrapOutcome.Ready,
    oidcSession: OidcLoginSession?
): PolicePhoneContext = PolicePhoneContext(
    policePhoneId = outcome.policePhoneId,
    apiBaseUrl = apiBaseUrl,
    tileBaseUrl = tileBaseUrl,
    objectStorageBaseUrl = objectStorageBaseUrl,
    allowedHosts = allowedHosts,
    accessToken = outcome.accessToken,
    accessTokenExpiresAtEpochMs = oidcSession?.accessTokenExpiresAtEpochMs,
    accountId = outcome.accessToken.accountIdClaim(),
    idToken = oidcSession?.idToken
)

private fun PolicePhoneContext.withOidcSession(oidcSession: OidcLoginSession): PolicePhoneContext = copy(
    accessToken = oidcSession.accessToken,
    accessTokenExpiresAtEpochMs = oidcSession.accessTokenExpiresAtEpochMs,
    accountId = oidcSession.accessToken.accountIdClaim(),
    idToken = oidcSession.idToken
)

private suspend fun ClockSyncState.syncClockForIncident(
    incidentId: String?,
    policePhoneContext: PolicePhoneContext?
): Boolean {
    val apiBaseUrl = policePhoneContext?.apiBaseUrl?.takeIf(String::isNotBlank) ?: return false
    return sync(
        client = SyncApiClient(
            apiClient = SuriMapApiClient(baseUrl = apiBaseUrl),
            accessTokenProvider = policePhoneContext.accessTokenProvider()
        ),
        incidentId = incidentId,
        policePhoneId = policePhoneContext.policePhoneId
    )
}

private suspend fun RoomOutboxReplay.flushPendingIfReady(
    incidentId: String?,
    policePhoneId: String?
): OutboxReplayResult? {
    val readyIncidentId = incidentId?.takeIf(String::isNotBlank) ?: return null
    val readyPolicePhoneId = policePhoneId?.takeIf(String::isNotBlank) ?: return null
    return flushPending(policePhoneId = readyPolicePhoneId, incidentId = readyIncidentId)
}

private suspend fun localIncidentPackageStatus(
    incidentId: String,
    policePhoneId: String?,
    installationDao: OfflinePackageInstallationDao
): IncidentPackageStatus {
    val readyPolicePhoneId = policePhoneId?.takeIf(String::isNotBlank) ?: return IncidentPackageStatus.NotInstalled
    val local =
        installationDao.find(
            incidentId = incidentId,
            policePhoneId = readyPolicePhoneId
        ) ?: return IncidentPackageStatus.NotInstalled
    return when {
        local.readyManifestVersion != null -> IncidentPackageStatus.Ready
        local.failedItems > 0 || local.status == "FAILED" -> IncidentPackageStatus.Failed
        else -> IncidentPackageStatus.NotInstalled
    }
}

private suspend fun resolveIncidentPackageStatus(
    incidentId: String,
    policePhoneId: String?,
    installationDao: OfflinePackageInstallationDao,
    repository: OfflinePackageRepository
): IncidentPackageStatus {
    val localStatus = localIncidentPackageStatus(incidentId, policePhoneId, installationDao)
    if (localStatus != IncidentPackageStatus.Ready) {
        return localStatus
    }
    val readyPolicePhoneId = policePhoneId ?: return localStatus
    val readyVersion =
        installationDao.find(incidentId = incidentId, policePhoneId = readyPolicePhoneId)?.readyManifestVersion
            ?: return localStatus

    val manifestVersion =
        runCatching {
            val response =
                repository.manifest(
                    OfflinePackageManifestQuery(
                        incidentId = incidentId,
                        policePhoneId = readyPolicePhoneId,
                        knownManifestRevision = readyVersion.toLong()
                    )
                )
            response.manifestVersionOrNull() ?: readyVersion
        }.getOrDefault(readyVersion)
    return if (manifestVersion > readyVersion) {
        IncidentPackageStatus.UpdateRequired
    } else {
        IncidentPackageStatus.Ready
    }
}

private fun SearchMapUiState.toIncidentHomeUiState(
    installation: OfflinePackageInstallationEntity?,
    pendingOutboxCount: Int,
    blockedOutboxCount: Int,
    refreshing: Boolean
): IncidentHomeUiState {
    val mapData = installation.toIncidentHomeMapData()
    return IncidentHomeUiState(
        incidentTitle = incidentTitle,
        missingPersonSummary = missingPersonSummary,
        incidentStatusLabel = incidentStatusLabel,
        openedAtLabel = openedAtLabel,
        missingPersonName = missingPersonName,
        missingPersonPhotoUrl = missingPersonPhotoUrl,
        lastSeenAtLabel = lastSeenAtLabel,
        lastSeenLocationLabel = lastSeenLocationLabel,
        appearanceLabel = appearanceLabel,
        opLabel = opLabel.toSearchRoundLabelForHome(),
        assignmentLabel = assignmentLabel.ifBlank { "담당 구역 확인 중" },
        assignmentCountLabel = assignmentCountLabel,
        assignmentRoleSummary = assignmentRoleSummary,
        assignmentItems = assignmentItems.map { assignment ->
            IncidentAssignmentUiState(
                displayName = assignment.displayName,
                roleLabel = assignment.roleLabel,
                accountTypeLabel = assignment.accountTypeLabel,
                organizationLabel = assignment.organizationLabel,
                assignedAtLabel = assignment.assignedAtLabel
            )
        },
        mapDataStatus = mapData.status,
        mapDataDetail = mapData.detail,
        syncLabel =
        when {
            blockedOutboxCount > 0 -> "확인 필요"
            pendingOutboxCount > 0 -> "자동 전송 대기"
            syncStatus == SearchMapSyncStatus.Offline -> "오프라인"
            else -> "최신 상태"
        },
        lastUpdatedLabel = installation.relativeUpdatedAtLabel(),
        pendingOutboxCount = pendingOutboxCount,
        blockedOutboxCount = blockedOutboxCount,
        refreshing = refreshing
    )
}

private data class IncidentHomeMapData(val status: IncidentHomeMapDataStatus, val detail: String)

private fun OfflinePackageInstallationEntity?.toIncidentHomeMapData(): IncidentHomeMapData = when {
    this == null ->
        IncidentHomeMapData(
            status = IncidentHomeMapDataStatus.Missing,
            detail = "오프라인 지도와 사건 기본 정보가 아직 단말에 준비되지 않았습니다."
        )

    readyManifestVersion != null && readyManifestVersion != manifestVersion ->
        IncidentHomeMapData(
            status = IncidentHomeMapDataStatus.Preparing,
            detail = "새 지도 데이터를 받고 있습니다. 이미 받아 둔 지도 데이터로 계속 볼 수 있습니다."
        )

    readyManifestVersion != null ->
        IncidentHomeMapData(
            status = IncidentHomeMapDataStatus.Ready,
            detail = "오프라인 지도와 사건 기본 정보가 준비되어 있습니다."
        )

    failedItems > 0 || status == "FAILED" ->
        IncidentHomeMapData(
            status = IncidentHomeMapDataStatus.NeedsAttention,
            detail = "일부 지도 데이터 준비가 실패했습니다. 실패 항목만 다시 확인하세요."
        )

    status == "DOWNLOADING" || completedItems in 1 until totalItems ->
        IncidentHomeMapData(
            status = IncidentHomeMapDataStatus.Preparing,
            detail = "지도 데이터 준비가 진행 중입니다."
        )

    else ->
        IncidentHomeMapData(
            status = IncidentHomeMapDataStatus.Missing,
            detail = "지도 데이터 준비 상태를 확인하세요."
        )
}

private fun OfflinePackageInstallationEntity?.relativeUpdatedAtLabel(): String {
    val updatedAt = this?.updatedAt ?: return "갱신 이력 없음"
    val elapsedMinutes = ((System.currentTimeMillis() - updatedAt).coerceAtLeast(0L) / 60_000L).toInt()
    return when {
        elapsedMinutes <= 0 -> "방금 갱신"
        elapsedMinutes < 60 -> "${elapsedMinutes}분 전 갱신"
        elapsedMinutes < 24 * 60 -> "${elapsedMinutes / 60}시간 전 갱신"
        else -> "${elapsedMinutes / (24 * 60)}일 전 갱신"
    }
}

private fun String.toSearchRoundLabelForHome(): String = replace(Regex("""OP\s*(\d+)차"""), "$1차 수색")

private fun OfflinePackageItemStatusEntity.toOfflinePackageItemStatus(): OfflinePackageItemStatus =
    OfflinePackageItemStatus(
        incidentId = incidentId,
        policePhoneId = policePhoneId,
        manifestId = manifestId,
        manifestVersion = manifestVersion,
        itemKey = itemKey,
        itemType = itemType,
        status = status,
        sourceVersion = sourceVersion,
        sourceHash = sourceHash,
        bytesTotal = bytesTotal,
        bytesDownloaded = bytesDownloaded
    )

private fun IncidentContext?.toSearchMapSessionContext(
    policePhoneContext: PolicePhoneContext?
): SearchMapSessionContext = SearchMapSessionContext(
    incidentId = this?.incidentId,
    currentOpId = this?.currentOpId,
    currentDutyShiftId = this?.currentDutyShiftId,
    currentOpLabel = this?.currentOpLabel,
    policePhoneId = policePhoneContext?.policePhoneId,
    accountId = policePhoneContext?.accountId,
    apiBaseUrl = policePhoneContext?.apiBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL,
    objectStorageBaseUrl = policePhoneContext?.objectStorageBaseUrl
        ?: BuildConfig.SURI_MAP_API_BASE_URL.trimEnd('/').removeSuffix("/api")
)

private suspend fun DutyShiftRepository.currentDutyShiftStartedAt(context: SearchMapSessionContext): Instant? {
    val incidentId = context.incidentId?.takeIf(String::isNotBlank) ?: return null
    val opId = context.currentOpId?.takeIf(String::isNotBlank) ?: return null
    val accountId = context.accountId?.takeIf(String::isNotBlank) ?: return null
    val response =
        runCatching {
            listDutyShifts(
                DutyShiftQuery(
                    incidentId = incidentId,
                    opId = opId,
                    accountId = accountId,
                    status = "ACTIVE"
                )
            )
        }.getOrNull() ?: return null
    if (!response.isSuccessful || response.body.isNullOrBlank()) {
        return null
    }
    return activeDutyShiftItem(response.body, context.currentDutyShiftId)?.startedAtInstant()
}

private fun activeDutyShiftItem(body: String, currentDutyShiftId: String?): JSONObject? {
    val items = dutyShiftItems(body)
    val expectedDutyShiftId = currentDutyShiftId?.takeIf(String::isNotBlank)
    repeat(items.length()) { index ->
        val item = items.optJSONObject(index) ?: return@repeat
        val status = item.optString("status")
        val itemId = item.optString("id").ifBlank { item.optString("dutyShiftId") }
        val active = status.isBlank() || status.equals("ACTIVE", ignoreCase = true)
        val matchesCurrent = expectedDutyShiftId == null || itemId == expectedDutyShiftId
        if (active && matchesCurrent) {
            return item
        }
    }
    return null
}

private fun dutyShiftItems(body: String): JSONArray {
    val trimmed = body.trim()
    return runCatching {
        if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            JSONObject(trimmed).optJSONArray("items") ?: JSONArray()
        }
    }.getOrElse { JSONArray() }
}

private fun JSONObject.startedAtInstant(): Instant? {
    val startedAt =
        optString("startedAt")
            .ifBlank { optString("started_at") }
            .ifBlank { optString("startTime") }
    return startedAt.takeIf(String::isNotBlank)?.let { value ->
        runCatching { Instant.parse(value) }.getOrNull()
    }
}

private fun Context.readLastSeenHandoverAt(context: SearchMapSessionContext): Instant? {
    val key = context.handoverSeenKey() ?: return null
    val value =
        getSharedPreferences(HANDOVER_PROMPT_PREFS_NAME, Context.MODE_PRIVATE)
            .getString(key, null)
            ?: return null
    return runCatching { Instant.parse(value) }.getOrNull()
}

private fun Context.writeLastSeenHandoverAt(context: SearchMapSessionContext, seenAt: Instant) {
    val key = context.handoverSeenKey() ?: return
    getSharedPreferences(HANDOVER_PROMPT_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(key, seenAt.toString())
        .apply()
}

private fun SearchMapSessionContext.handoverSeenKey(): String? {
    val incidentId = incidentId?.takeIf(String::isNotBlank) ?: return null
    val dutyShiftId = currentDutyShiftId?.takeIf(String::isNotBlank) ?: return null
    val policePhoneId = policePhoneId?.takeIf(String::isNotBlank) ?: return null
    val opId = currentOpId?.takeIf(String::isNotBlank) ?: "op-unknown"
    return listOf("last_seen_handover_at", incidentId, opId, dutyShiftId, policePhoneId)
        .joinToString(separator = ":")
}

private fun IncidentContext?.toMarkerDetailSessionContext(
    policePhoneContext: PolicePhoneContext?,
    markerId: String?
): MarkerDetailSessionContext = MarkerDetailSessionContext(
    incidentId = this?.incidentId,
    opId = this?.currentOpId,
    policePhoneId = policePhoneContext?.policePhoneId,
    accountId = policePhoneContext?.accountId,
    markerId = markerId,
    onDuty = this?.onDuty == true
)

private fun IncidentContext?.toHandoverSessionContext(policePhoneContext: PolicePhoneContext?): HandoverSessionContext =
    HandoverSessionContext(
        incidentId = this?.incidentId,
        opId = this?.currentOpId,
        opLabel = this?.currentOpLabel,
        dutyShiftId = this?.currentDutyShiftId,
        policePhoneId = policePhoneContext?.policePhoneId,
        accountId = policePhoneContext?.accountId
    )

private fun SearchMapSessionContext.toSearchPathWriteContext(): SearchPathWriteContext = SearchPathWriteContext(
    incidentId = incidentId,
    opId = currentOpId,
    accountId = accountId,
    policePhoneId = policePhoneId
)

private fun SearchMapSessionContext.toMarkerWriteContext(): MarkerWriteContext = MarkerWriteContext(
    incidentId = incidentId,
    opId = currentOpId,
    policePhoneId = policePhoneId,
    accountId = accountId
)

private fun MarkerDetailSessionContext.toMarkerWriteContext(): MarkerWriteContext = MarkerWriteContext(
    incidentId = incidentId,
    opId = opId,
    policePhoneId = policePhoneId,
    accountId = accountId
)

private fun MarkerDetailUiState.toMarkerUpsertInput(): MarkerUpsertInput = MarkerUpsertInput(
    type = markerType.apiValue,
    location =
    if (lon != null && lat != null) {
        MarkerLocation(lon = lon, lat = lat)
    } else {
        null
    },
    memo = memo
)

private fun Context.createMarkerPhotoCaptureUri(markerId: String): Uri? = runCatching {
    val imageDir = File(cacheDir, "marker-photos").apply { mkdirs() }
    val safeMarkerId =
        markerId
            .filter { char -> char.isLetterOrDigit() || char == '-' || char == '_' }
            .ifBlank { "marker" }
    val imageFile = File.createTempFile("marker-$safeMarkerId-", ".jpg", imageDir)
    FileProvider.getUriForFile(this, "$packageName.fileprovider", imageFile)
}.getOrNull()

private suspend fun Context.markerPhotoUploadPayload(markerId: String, uri: Uri): MarkerPhotoUploadPayload? =
    withContext(Dispatchers.IO) { MarkerPhotoPayloadReader.read(this@markerPhotoUploadPayload, markerId, uri) }

private fun Context.showRecordSaveFailure() {
    Toast.makeText(this, "기록을 저장하지 못했습니다. 사건 상태를 확인해 주세요.", Toast.LENGTH_SHORT).show()
}

private fun Context.showMarkerPhotoSaveFailure() {
    Toast.makeText(this, "사진을 저장하지 못했습니다. 다시 선택해 주세요.", Toast.LENGTH_SHORT).show()
}

private fun Context.hasReadableMarkerPhoto(uri: Uri): Boolean = runCatching {
    contentResolver.openInputStream(uri)?.use { input ->
        input.read() >= 0
    } ?: false
}.getOrDefault(false)

private fun Context.openMarkerPhoto(url: String?) {
    val target = url?.takeIf(String::isNotBlank) ?: return
    val intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(target))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching {
        startActivity(intent)
    }.onFailure {
        Toast.makeText(this, "사진을 열 수 없습니다.", Toast.LENGTH_SHORT).show()
    }
}

private fun HandoverSessionContext.toHandoverWriteContext(): HandoverWriteContext = HandoverWriteContext(
    incidentId = incidentId,
    opId = opId,
    dutyShiftId = dutyShiftId,
    policePhoneId = policePhoneId,
    accountId = accountId
)

private fun IncidentContext?.toDutyShiftWriteContext(policePhoneContext: PolicePhoneContext?): DutyShiftWriteContext =
    DutyShiftWriteContext(
        incidentId = this?.incidentId,
        opId = this?.currentOpId,
        dutyShiftId = this?.currentDutyShiftId,
        policePhoneId = policePhoneContext?.policePhoneId,
        accountId = policePhoneContext?.accountId
    )

private fun HandoverMemoUiState.withContext(context: HandoverSessionContext): HandoverMemoUiState = copy(
    subtitle = context.handoverMemoSubtitle(),
    memoText = "",
    offline = true
).withTargetContext(context)

private fun HandoverMemoUiState.withTargetContext(context: HandoverSessionContext): HandoverMemoUiState {
    val target = selectedTarget.toHandoverTargetContext(context)
    return copy(
        selectedTargetTitle = target.title,
        selectedTargetSubtitle = target.subtitle
    )
}

private fun HandoverMemoUiState.toHandoverMemoInput(context: HandoverSessionContext): HandoverMemoInput {
    val target = selectedTarget.toHandoverTargetContext(context)
    return HandoverMemoInput(
        memoTargetType = target.apiType,
        memoTargetId = target.targetId,
        content = memoText
    )
}

private fun HandoverSessionContext.handoverMemoSubtitle(): String = "$displayOpLabel · 교대 인수인계"

private fun HandoverMemoTarget.toHandoverTargetContext(context: HandoverSessionContext): HandoverTargetContext =
    when (this) {
        HandoverMemoTarget.OP ->
            HandoverTargetContext(
                apiType = "OPERATIONAL_PERIOD",
                targetId = context.opId?.takeIf(String::isNotBlank),
                title = context.displayOpLabel,
                subtitle = "활성 운영 기간"
            )

        HandoverMemoTarget.Path ->
            HandoverTargetContext(
                apiType = "SEARCH_PATH",
                targetId = null,
                title = "${context.displayOpLabel} 경로",
                subtitle = "${context.displayOpLabel} 기준 경로"
            )

        HandoverMemoTarget.Area ->
            HandoverTargetContext(
                apiType = "SEARCH_AREA",
                targetId = null,
                title = "${context.displayOpLabel} 구역",
                subtitle = "${context.displayOpLabel} 기준 구역"
            )

        HandoverMemoTarget.DutyShift ->
            HandoverTargetContext(
                apiType = "DUTY_SHIFT",
                targetId = context.dutyShiftId?.takeIf(String::isNotBlank),
                title = if (context.dutyShiftId.isNullOrBlank()) "근무 미선택" else "현재 근무",
                subtitle = "교대 인수인계"
            )

        HandoverMemoTarget.Marker ->
            HandoverTargetContext(
                apiType = "MARKER",
                targetId = null,
                title = "${context.displayOpLabel} 마커",
                subtitle = "${context.displayOpLabel} 기준 마커"
            )
    }

private data class HandoverTargetContext(
    val apiType: String,
    val targetId: String?,
    val title: String,
    val subtitle: String
)

// 근무를 종료한 뒤에도 저장된 지도 상태에는 끝난 수색 경로가 남아 있을 수 있어 근무 중일 때만 이어받는다.
internal fun SearchMapUiState.activeSearchPathId(onDuty: Boolean): String? {
    if (!onDuty) return null
    return activeSearchPathId?.takeIf(String::isNotBlank)
        ?: layers.firstOrNull { layer -> layer.kind == SearchLayerKind.Path && layer.highlighted }?.overlayId
}

private fun SearchMapUiState.markerDetailLoadingState(markerId: String): MarkerDetailUiState {
    val markerLayer =
        layers.firstOrNull { layer ->
            layer.kind == SearchLayerKind.Marker && layer.overlayId == markerId
        }
    val markerType = markerLayer?.markerType.toMarkerTypeOrNote()
    val title =
        markerLayer
            ?.label
            ?.takeIf(String::isNotBlank)
            ?.takeIf { label -> label != markerType.label }
            ?: "마커 정보"
    return MarkerDetailUiState.loading(
        markerId = markerId,
        markerType = markerType,
        title = title
    )
}

private fun String?.toMarkerTypeOrNote(): MarkerType =
    MarkerType.entries.firstOrNull { markerType -> markerType.apiValue == this } ?: MarkerType.NOTE

private fun SearchMapUiState.withCurrentLocationViewport(fix: GpsLocationFix?): SearchMapUiState {
    val normalizedFix = fix ?: return this
    val currentLocationLayer =
        SearchMapLayerUiState(
            label = "",
            kind = SearchLayerKind.CurrentLocation,
            highlighted = true,
            overlayId = "current-location",
            geoJson = """{"type":"Point","coordinates":[${normalizedFix.lon},${normalizedFix.lat}]}""",
            bearingDegrees = normalizedFix.bearingDegrees?.normalizeBearingDegrees()
        )
    val nextLayers = layers.filterNot { layer -> layer.kind == SearchLayerKind.CurrentLocation } + currentLocationLayer
    if (viewportBounds != null) {
        return copy(layers = nextLayers)
    }
    return copy(
        layers = nextLayers,
        viewportBounds = normalizedFix.toSearchMapViewportBounds()
    )
}

internal fun SearchMapUiState.centerOnCurrentLocation(fix: GpsLocationFix): SearchMapUiState =
    withCurrentLocationViewport(fix).copy(
        viewportBounds = fix.toSearchMapViewportBounds(),
        focusedMarkerId = null
    )

internal fun SearchMapUiState.preserveViewportFrom(previous: SearchMapUiState): SearchMapUiState =
    previous.viewportBounds?.let { bounds -> copy(viewportBounds = bounds) } ?: this

internal fun SearchMapUiState.preserveMapContentFrom(previous: SearchMapUiState): SearchMapUiState {
    val hasLoadedGeometry = layers.any { layer -> !layer.geoJson.isNullOrBlank() }
    val hasPreviousGeometry = previous.layers.any { layer -> !layer.geoJson.isNullOrBlank() }
    if (hasLoadedGeometry || !hasPreviousGeometry) {
        return preserveViewportFrom(previous)
    }
    return copy(
        layers = previous.layers,
        viewportBounds = previous.viewportBounds ?: viewportBounds,
        assignmentLabel = previous.assignmentLabel.ifBlank { assignmentLabel },
        movementSummary = previous.movementSummary.ifBlank { movementSummary },
        activeSearchPathId = previous.activeSearchPathId ?: activeSearchPathId,
        activeSearchPathStartedAtEpochMs =
        previous.activeSearchPathStartedAtEpochMs ?: activeSearchPathStartedAtEpochMs,
        focusedMarkerId = focusedMarkerId ?: previous.focusedMarkerId
    )
}

// 지도에 사건 전체 구역이 아직 없을 때만 그 층과 viewport를 넣는다. 다른 층과 쓰기 가능 여부는 그대로 둔다.
internal fun SearchMapUiState.withOverallSearchAreaFrom(loaded: SearchMapUiState): SearchMapUiState {
    if (layers.any { layer -> layer.kind == SearchLayerKind.Overall && !layer.geoJson.isNullOrBlank() }) return this
    val overallLayer =
        loaded.layers.firstOrNull { layer -> layer.kind == SearchLayerKind.Overall && !layer.geoJson.isNullOrBlank() }
            ?: return this
    return copy(
        layers = listOf(overallLayer) + layers.filterNot { layer -> layer.kind == SearchLayerKind.Overall },
        viewportBounds = viewportBounds ?: loaded.viewportBounds
    )
}

internal fun SearchMapUiState.restoreViewport(bounds: SearchMapViewportBounds?): SearchMapUiState =
    bounds?.let { copy(viewportBounds = it) } ?: this

private fun SearchMapUiState.assignedTeamSearchAreaBoundaries(): List<AssignedSearchAreaBoundary> = layers
    .filter { layer ->
        layer.kind == SearchLayerKind.Team &&
            layer.assignedToCurrentPhone &&
            !layer.geoJson.isNullOrBlank()
    }
    .map { layer ->
        AssignedSearchAreaBoundary(
            searchAreaId = layer.overlayId.orEmpty(),
            label = layer.label.ifBlank { "담당 구역" },
            geoJson = layer.geoJson.orEmpty()
        )
    }

private fun GpsLocationFix.toSearchMapViewportBounds(): SearchMapViewportBounds {
    val delta = 0.003
    return SearchMapViewportBounds(
        south = lat - delta,
        west = lon - delta,
        north = lat + delta,
        east = lon + delta
    )
}

private fun Double.normalizeBearingDegrees(): Double {
    val normalized = this % 360.0
    return if (normalized < 0.0) normalized + 360.0 else normalized
}

private data class BatterySnapshot(val percent: Int, val charging: Boolean)

private data class OfflinePackageInstallationRead(val installation: OfflinePackageInstallationEntity?)

private fun Context.currentBatterySnapshot(): BatterySnapshot =
    registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?.toBatterySnapshot()
        ?: BatterySnapshot(percent = 100, charging = true)

private fun Intent.toBatterySnapshot(): BatterySnapshot {
    val level = getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    val status = getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
    val percent =
        if (level >= 0 && scale > 0) {
            ((level * 100f) / scale).toInt().coerceIn(0, 100)
        } else {
            100
        }
    val charging =
        status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    return BatterySnapshot(percent = percent, charging = charging)
}

private fun Context.hasLocationPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

internal fun canUpdateSearchPathLocationService(
    offlineStartupState: OfflineStartupState?,
    offlineStartupHandled: Boolean
): Boolean = when (offlineStartupState) {
    null -> false
    OfflineStartupState.RequiresConnection -> true
    OfflineStartupState.IncidentList,
    is OfflineStartupState.SearchMap -> offlineStartupHandled
}

internal enum class SearchPathLocationServiceAction {
    Leave,
    Start,
    Stop
}

// 사건에 들어간 뒤에만 수색 경로 기록을 시작한다.
internal fun searchPathLocationServiceAction(
    entered: Boolean,
    recoveryPending: Boolean,
    recording: Boolean
): SearchPathLocationServiceAction = when {
    !entered -> SearchPathLocationServiceAction.Stop
    // 들어간 뒤 이어 갈 수색을 적용하기까지는 그대로 둔다.
    recoveryPending -> SearchPathLocationServiceAction.Leave
    recording -> SearchPathLocationServiceAction.Start
    else -> SearchPathLocationServiceAction.Stop
}

private enum class SearchMapLocationPermissionAction {
    StartSearch,
    CenterMap
}

private fun SearchMapUiState.markerCreationLocation(): MarkerLocation? = viewportBounds?.let { bounds ->
    MarkerLocation(
        lon = (bounds.west + bounds.east) / 2.0,
        lat = (bounds.south + bounds.north) / 2.0
    )
}

private fun GpsLocationFix?.toMarkerLocation(): MarkerLocation? =
    this?.let { fix -> MarkerLocation(lon = fix.lon, lat = fix.lat) }

private fun MarkerCreateSheetUiState.toMarkerUpsertInput(): MarkerUpsertInput = MarkerUpsertInput(
    markerId = draftMarkerId,
    type = selectedType.apiValue,
    location = selectedLocation?.let { MarkerLocation(lon = it.lon, lat = it.lat) },
    supportRequestType = supportRequestType?.apiValue,
    memo = memo,
    photos =
    photos.mapNotNull { photo ->
        val photoId = photo.photoId ?: return@mapNotNull null
        val contentType = photo.contentType ?: return@mapNotNull null
        val sizeBytes = photo.sizeBytes ?: return@mapNotNull null
        MarkerCreatePhotoInput(
            photoId = photoId,
            sizeBytes = sizeBytes,
            contentType = contentType,
            width = photo.width,
            height = photo.height,
            checksumSha256 = photo.checksumSha256,
            clientTs = photo.clientTs
        )
    }
)

private fun MarkerCreateSheetUiState.hasUnsavedCreateDraft(): Boolean = memo.isNotBlank() ||
    selectedType != MarkerType.CLUE ||
    supportRequestType != null ||
    photos.isNotEmpty() ||
    manualLocationAdjusted

private fun MarkerCreateSheetUiState.withCurrentLocation(location: MarkerLocation?): MarkerCreateSheetUiState =
    if (location == null) {
        copy(selectedLocation = null, locationLabel = "지도 기준 위치 확인 필요")
    } else {
        withCurrentLocation(lon = location.lon, lat = location.lat)
    }

private fun MarkerCreateSheetUiState.withManualLocation(location: MarkerLocation?): MarkerCreateSheetUiState =
    if (location == null) {
        copy(selectedLocation = null, locationLabel = "지도 기준 위치 확인 필요")
    } else {
        withManualLocation(lon = location.lon, lat = location.lat)
    }

private fun MapLibreRuntimeMapState.withPreparedViewport(prepared: SearchMapUiState?): MapLibreRuntimeMapState =
    prepared?.viewportBounds?.let { bounds ->
        copy(
            initialBounds =
            MapLibreViewportBounds(
                south = bounds.south,
                west = bounds.west,
                north = bounds.north,
                east = bounds.east
            )
        )
    } ?: this

private fun PolicePhoneContext?.toMapLibreRuntimeMapState(): MapLibreRuntimeMapState = MapLibreRuntimeMapState(
    apiBaseUrl = this?.tileBaseUrl ?: BuildConfig.SURI_MAP_API_BASE_URL,
    policePhoneId = this?.policePhoneId,
    accessToken = this?.accessToken,
    initialBounds =
    if (BuildConfig.SURI_MAP_DEBUG_MAP_ONLY) {
        DebugMapOnlyGwangjuBounds
    } else {
        null
    }
)

private val DebugMapOnlyGwangjuBounds =
    MapLibreViewportBounds(
        south = 35.052595,
        west = 126.647507,
        north = 35.256837,
        east = 127.017482
    )

private fun debugStartDestination(): String = if (BuildConfig.SURI_MAP_DEBUG_MAP_ONLY) {
    PolicePhoneRoute.SearchMap.route
} else {
    PolicePhoneRoute.AuthBootstrap.route
}

private fun debugMapOnlyIncidentContext(): IncidentContext? {
    if (!BuildConfig.SURI_MAP_DEBUG_MAP_ONLY) return null
    val incidentId = BuildConfig.SURI_MAP_DEBUG_MAP_ONLY_INCIDENT_ID.takeIf(String::isNotBlank) ?: return null
    return IncidentContext(
        incidentId = incidentId,
        currentOpId = BuildConfig.SURI_MAP_DEBUG_MAP_ONLY_OP_ID.takeIf(String::isNotBlank),
        currentDutyShiftId = BuildConfig.SURI_MAP_DEBUG_MAP_ONLY_DUTY_SHIFT_ID.takeIf(String::isNotBlank),
        onDuty = true
    )
}

private fun debugMapOnlyPolicePhoneContext(): PolicePhoneContext? {
    if (!BuildConfig.SURI_MAP_DEBUG_MAP_ONLY) return null
    val policePhoneId = BuildConfig.SURI_MAP_DEBUG_MAP_ONLY_POLICE_PHONE_ID.takeIf(String::isNotBlank) ?: return null
    val apiBaseUrl = BuildConfig.SURI_MAP_API_BASE_URL
    return PolicePhoneContext(
        policePhoneId = policePhoneId,
        apiBaseUrl = apiBaseUrl,
        tileBaseUrl = apiBaseUrl,
        objectStorageBaseUrl = apiBaseUrl,
        accessToken = BuildConfig.SURI_MAP_DEBUG_MAP_ONLY_ACCESS_TOKEN.takeIf(String::isNotBlank),
        accountId = BuildConfig.SURI_MAP_DEBUG_MAP_ONLY_ACCESS_TOKEN.accountIdClaim()
    )
}

private fun debugCurrentLocationFix(): GpsLocationFix? {
    if (!BuildConfig.DEBUG) return null
    val lon = BuildConfig.SURI_MAP_DEBUG_CURRENT_LOCATION_LON.toDoubleOrNull() ?: return null
    val lat = BuildConfig.SURI_MAP_DEBUG_CURRENT_LOCATION_LAT.toDoubleOrNull() ?: return null
    return GpsLocationFix(
        lon = lon,
        lat = lat,
        bearingDegrees =
        BuildConfig.SURI_MAP_DEBUG_CURRENT_LOCATION_BEARING_DEGREES.toDoubleOrNull()?.normalizeBearingDegrees(),
        speedMps = null,
        horizontalAccuracyM = null,
        capturedAt = Instant.now()
    )
}

private fun NavHostController.navigateToSingleTop(route: PolicePhoneRoute) {
    navigateToSingleTop(route.route)
}

private fun NavHostController.navigateToSingleTop(route: String) {
    navigate(route) {
        launchSingleTop = true
    }
}

private fun NavHostController.navigateBackToParentRoute(route: PolicePhoneRoute) {
    if (popBackStack(route.route, inclusive = false)) {
        return
    }
    navigateToIncidentContextRoute(route)
}

private fun NavHostController.navigateToIncidentContextRoute(route: PolicePhoneRoute) {
    when (route) {
        PolicePhoneRoute.IncidentHome -> navigateToIncidentHomeRoot()
        PolicePhoneRoute.SearchMap,
        PolicePhoneRoute.WorkStatus,
        PolicePhoneRoute.HandoverSummary,
        PolicePhoneRoute.BlockedOutbox -> navigateToIncidentTopLevel(route)
        PolicePhoneRoute.OfflinePackage,
        PolicePhoneRoute.HandoverMemo,
        PolicePhoneRoute.MarkerDetail -> {
            navigateToIncidentHomeRoot()
            navigateToSingleTop(route)
        }
        PolicePhoneRoute.AuthBootstrap,
        PolicePhoneRoute.IncidentList -> navigateToSingleTop(route)
    }
}

private fun NavHostController.navigateToIncidentTopLevel(route: PolicePhoneRoute) {
    navigate(PolicePhoneRoute.SearchMap.route) {
        popUpTo(PolicePhoneRoute.IncidentList.route) {
            inclusive = false
        }
        launchSingleTop = true
    }
    if (route != PolicePhoneRoute.SearchMap) {
        navigateToSingleTop(route)
    }
}

private fun NavHostController.navigateToIncidentHomeRoot() {
    if (popBackStack(PolicePhoneRoute.IncidentHome.route, inclusive = false)) {
        return
    }
    popBackStack(PolicePhoneRoute.IncidentList.route, inclusive = false)
    navigateToSingleTop(PolicePhoneRoute.IncidentHome)
}

private fun NavHostController.navigateToOfflinePackagePreparation() {
    navigate(PolicePhoneRoute.OfflinePackage.route) {
        popUpTo(PolicePhoneRoute.IncidentList.route) {
            inclusive = false
        }
        launchSingleTop = true
    }
}

private fun NavHostController.navigateToIncidentListRoot() {
    navigate(PolicePhoneRoute.IncidentList.route) {
        popUpTo(PolicePhoneRoute.IncidentList.route) {
            inclusive = true
        }
        launchSingleTop = true
    }
}

private fun NavHostController.navigateToAuthBootstrapRoot() {
    navigate(PolicePhoneRoute.AuthBootstrap.route) {
        popUpTo(graph.startDestinationId) {
            inclusive = true
        }
        launchSingleTop = true
    }
}
