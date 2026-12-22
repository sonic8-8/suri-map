package com.surimap.ui.navigation

import android.util.Base64
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.surimap.core.network.AccessTokenProvider
import com.surimap.core.operationalperiod.ActiveDuty
import java.nio.charset.StandardCharsets
import org.json.JSONObject

enum class PolicePhoneRoute(val route: String) {
    AuthBootstrap("auth_bootstrap"),
    IncidentList("incident_list"),
    IncidentHome("incident_home"),
    OfflinePackage("offline_package"),
    SearchMap("search_map"),
    WorkStatus("work_status"),
    HandoverSummary("handover_summary"),
    HandoverMemo("handover_memo"),
    MarkerDetail("marker_detail"),
    BlockedOutbox("blocked_outbox")
}

object PolicePhoneRoutes {
    val all: List<PolicePhoneRoute> =
        listOf(
            PolicePhoneRoute.AuthBootstrap,
            PolicePhoneRoute.IncidentList,
            PolicePhoneRoute.IncidentHome,
            PolicePhoneRoute.OfflinePackage,
            PolicePhoneRoute.SearchMap,
            PolicePhoneRoute.WorkStatus,
            PolicePhoneRoute.HandoverSummary,
            PolicePhoneRoute.HandoverMemo,
            PolicePhoneRoute.MarkerDetail,
            PolicePhoneRoute.BlockedOutbox
        )

    fun fromNavigationRoute(route: String?): PolicePhoneRoute? {
        if (route.isNullOrBlank()) return null
        return all.firstOrNull { candidate ->
            route == candidate.route ||
                route.startsWith("${candidate.route}?") ||
                route.startsWith("${candidate.route}/")
        }
    }
}

data class PolicePhoneBottomNavItem(val route: PolicePhoneRoute, val label: String, val contentDescription: String)

object PolicePhoneBottomNavigation {
    val items: List<PolicePhoneBottomNavItem> =
        listOf(
            PolicePhoneBottomNavItem(
                route = PolicePhoneRoute.IncidentHome,
                label = "사건",
                contentDescription = "현재 사건 정보"
            ),
            PolicePhoneBottomNavItem(
                route = PolicePhoneRoute.SearchMap,
                label = "지도",
                contentDescription = "수색 지도"
            ),
            PolicePhoneBottomNavItem(
                route = PolicePhoneRoute.HandoverSummary,
                label = "인수인계",
                contentDescription = "인수인계"
            ),
            PolicePhoneBottomNavItem(
                route = PolicePhoneRoute.BlockedOutbox,
                label = "미전송",
                contentDescription = "처리 불가 미전송 큐"
            )
        )

    private val itemRoutes: Set<PolicePhoneRoute> = items.mapTo(mutableSetOf()) { it.route }
    private val incidentContextRoutes: Set<PolicePhoneRoute> =
        itemRoutes +
            PolicePhoneRoute.OfflinePackage +
            PolicePhoneRoute.WorkStatus +
            PolicePhoneRoute.HandoverMemo +
            PolicePhoneRoute.MarkerDetail

    fun shouldShow(currentRoute: PolicePhoneRoute?, incidentScreensOpen: Boolean): Boolean =
        incidentScreensOpen && currentRoute != null && currentRoute in incidentContextRoutes

    fun selectedRouteFor(currentRoute: PolicePhoneRoute?): PolicePhoneRoute? = when (currentRoute) {
        PolicePhoneRoute.OfflinePackage -> PolicePhoneRoute.IncidentHome
        PolicePhoneRoute.WorkStatus -> PolicePhoneRoute.SearchMap
        PolicePhoneRoute.HandoverMemo -> PolicePhoneRoute.HandoverSummary
        PolicePhoneRoute.MarkerDetail -> PolicePhoneRoute.SearchMap
        else -> currentRoute?.takeIf(itemRoutes::contains)
    }
}

object PolicePhoneBackNavigation {
    fun parentRouteFor(currentRoute: PolicePhoneRoute?, incidentScreensOpen: Boolean = true): PolicePhoneRoute? =
        when (currentRoute) {
            PolicePhoneRoute.OfflinePackage ->
                if (incidentScreensOpen) PolicePhoneRoute.IncidentHome else PolicePhoneRoute.IncidentList
            PolicePhoneRoute.WorkStatus -> PolicePhoneRoute.SearchMap
            PolicePhoneRoute.HandoverMemo -> PolicePhoneRoute.HandoverSummary
            PolicePhoneRoute.MarkerDetail -> PolicePhoneRoute.SearchMap
            PolicePhoneRoute.IncidentHome,
            PolicePhoneRoute.SearchMap,
            PolicePhoneRoute.WorkStatus,
            PolicePhoneRoute.HandoverSummary,
            PolicePhoneRoute.BlockedOutbox,
            PolicePhoneRoute.AuthBootstrap,
            PolicePhoneRoute.IncidentList,
            null -> null
        }
}

data class IncidentContext(
    val incidentId: String,
    val currentOpId: String? = null,
    val currentOpLabel: String? = null,
    val currentDutyShiftId: String? = null,
    // false이면 조회 모드다. 근무 시작 요청이 서버에 저장되기 전에는 true여도 currentDutyShiftId가 null이다.
    val onDuty: Boolean = false
)

data class PolicePhoneContext(
    val policePhoneId: String,
    val apiBaseUrl: String,
    val tileBaseUrl: String,
    val objectStorageBaseUrl: String,
    val allowedHosts: Set<String> = emptySet(),
    val accessToken: String? = null,
    val accessTokenExpiresAtEpochMs: Long? = null,
    val accountId: String? = accessToken.accountIdClaim(),
    // 사건 선택 화면의 계정 버튼에 보일 이름과 소속은 이 ID token의 claim 값이다.
    val idToken: String? = null
)

fun PolicePhoneContext?.accessTokenProvider(): AccessTokenProvider =
    AccessTokenProvider { this?.accessToken?.takeIf(String::isNotBlank) }

fun PolicePhoneContext?.offlineStartupAccountId(): String? = this
    ?.takeIf { !it.accessToken.isNullOrBlank() }
    ?.accountId
    ?.takeIf(String::isNotBlank)

fun String?.accountIdClaim(): String? = jwtPayload()?.optString("accountId")?.takeIf(String::isNotBlank)

// 토큰이 발급된 시각이다. 갱신할 때마다 access token이 새로 발급되므로 마지막 갱신 시각으로 쓴다.
fun String?.issuedAtEpochMsClaim(): Long? = jwtPayload()?.optLong("iat", 0L)?.takeIf { it > 0L }?.times(1_000L)

internal fun String?.jwtPayload(): JSONObject? {
    val token = this?.takeIf(String::isNotBlank) ?: return null
    val payloadPart = token.split('.').getOrNull(1)?.takeIf(String::isNotBlank) ?: return null
    return runCatching {
        val decoded = Base64.decode(payloadPart, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        JSONObject(String(decoded, StandardCharsets.UTF_8))
    }.getOrNull()
}

// 타일을 다 받은 것을 확인하고 들어간 사건이다.
@Stable
class IncidentEntryState(enteredIncidentId: String? = null, openIncidentId: String? = null) {
    // 수색 경로를 기록해도 되는 사건이다. 사건 목록으로 나가도 유지된다.
    var enteredIncidentId by mutableStateOf(enteredIncidentId)
        internal set

    // 화면을 열어도 되는 사건이다. 사건 목록으로 나가면 비워서, 다시 들어갈 때 새 버전을 확인한다.
    var openIncidentId by mutableStateOf(openIncidentId)
        internal set

    fun save(processToken: String): List<String> =
        listOf(processToken, enteredIncidentId.orEmpty(), openIncidentId.orEmpty())

    companion object {
        // 앱을 다시 켰으면 저장된 값을 버리고 타일을 다시 확인한다.
        fun restore(saved: List<String>, processToken: String): IncidentEntryState =
            if (saved.firstOrNull() == processToken) {
                IncidentEntryState(
                    enteredIncidentId = saved[1].takeIf(String::isNotBlank),
                    openIncidentId = saved[2].takeIf(String::isNotBlank)
                )
            } else {
                IncidentEntryState()
            }
    }
}

@Stable
class IncidentSessionState(
    initialIncidentContext: IncidentContext? = null,
    initialPolicePhoneContext: PolicePhoneContext? = null,
    private val entry: IncidentEntryState = IncidentEntryState()
) {
    var incidentContext by mutableStateOf(initialIncidentContext)
        private set
    var policePhoneContext by mutableStateOf(initialPolicePhoneContext)
        private set

    val entered: Boolean
        get() = incidentContext != null && incidentContext?.incidentId == entry.enteredIncidentId

    val screensOpen: Boolean
        get() = incidentContext != null && incidentContext?.incidentId == entry.openIncidentId

    fun enterIncident(context: IncidentContext) {
        incidentContext = context
        entry.enteredIncidentId = context.incidentId
        entry.openIncidentId = context.incidentId
    }

    fun closeIncidentScreens() {
        entry.openIncidentId = null
    }

    // 사건에서 나가지 않고 새 수색 차수로 넘어간다. 화면을 다시 열 때 사건에 들어갈 때와 같은 규칙으로 타일과 근무를 확인한다.
    fun moveToOperationalPeriod(incidentId: String, opId: String?): Boolean {
        val current = incidentContext ?: return false
        if (current.incidentId != incidentId || (opId != null && current.currentOpId == opId)) {
            return false
        }
        incidentContext = IncidentContext(incidentId = incidentId, currentOpId = opId)
        entry.openIncidentId = null
        return true
    }

    // FCM으로 받은 전환은 지금 수색 차수가 그 전환의 이전 수색 차수(fromOpId)일 때만 적용한다.
    // 늦게 온 앞 전환의 메시지로 이전 수색 차수에 되돌아가지 않게 하려는 것이다. 놓친 전환은 60초 확인이나 들어가기 확인에서 반영된다.
    // fromOpId가 null이면 수색 차수가 없던 사건에 첫 수색 차수가 열린 메시지다.
    fun moveByTransitionMessage(incidentId: String, opId: String, fromOpId: String?): Boolean {
        if (incidentContext?.currentOpId != fromOpId) {
            return false
        }
        return moveToOperationalPeriod(incidentId, opId)
    }

    private fun resetEntry() {
        entry.enteredIncidentId = null
        entry.openIncidentId = null
    }

    fun activatePolicePhoneContext(context: PolicePhoneContext) {
        val previousAccountId = policePhoneContext?.accountId?.takeIf(String::isNotBlank)
        val nextAccountId = context.accountId?.takeIf(String::isNotBlank)
        if (incidentContext != null && previousAccountId != nextAccountId) {
            clearIncidentContext()
        }
        policePhoneContext = context
    }

    fun clearOidcSession() {
        policePhoneContext =
            policePhoneContext?.copy(
                accessToken = null,
                accessTokenExpiresAtEpochMs = null
            )
    }

    fun activateIncidentContext(context: IncidentContext) {
        if (incidentContext?.incidentId != context.incidentId) {
            resetEntry()
        }
        incidentContext = context
    }

    // 사건 목록에서 사건 카드를 눌렀을 때 쓴다. 수색 차수와 근무는 들어가기 전 확인에서 조회한다.
    // 이미 들어간 사건이면 목록의 값으로 바꾸지 않는다. 목록의 수색 차수가 비었거나 오래됐으면 진행 중인 수색 경로 기록이 멈추기 때문이다.
    fun selectIncident(context: IncidentContext) {
        if (!entered || incidentContext?.incidentId != context.incidentId) {
            activateIncidentContext(context)
        }
    }

    fun startDuty(duty: ActiveDuty) {
        updateDuty(duty.incidentId, duty.opId) { it.copy(currentDutyShiftId = duty.dutyShiftId, onDuty = true) }
    }

    fun endDuty(incidentId: String, opId: String?) {
        updateDuty(incidentId, opId) { it.copy(currentDutyShiftId = null, onDuty = false) }
    }

    // 근무를 저장하는 동안 다른 사건이나 새 수색 차수로 넘어갔으면 그 사건의 근무 상태를 바꾸지 않는다.
    private fun updateDuty(incidentId: String, opId: String?, change: (IncidentContext) -> IncidentContext) {
        incidentContext
            ?.takeIf { it.incidentId == incidentId && it.currentOpId == opId }
            ?.let { incidentContext = change(it) }
    }

    fun clearIncidentContext() {
        incidentContext = null
        resetEntry()
    }

    fun clearPolicePhoneContext() {
        clearIncidentContext()
        policePhoneContext = null
    }
}
