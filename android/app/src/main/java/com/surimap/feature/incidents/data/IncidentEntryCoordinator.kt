package com.surimap.feature.incidents.data

import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.network.SuriMapNetworkException
import com.surimap.core.offline.couldNotCheckManifest
import com.surimap.core.offline.hasNoManifestToDownload
import com.surimap.core.offline.manifestVersionOrNull
import com.surimap.ui.navigation.IncidentContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

sealed interface IncidentEntryResult {
    data class Entered(val context: IncidentContext) : IncidentEntryResult

    data object TilesRequired : IncidentEntryResult

    // 서버에서 수색 차수가 바뀌었다. 화면을 열지 않고 새 수색 차수로 넘어간 뒤 다시 들어간다.
    data class OperationalPeriodChanged(val context: IncidentContext) : IncidentEntryResult
}

// 사건에 들어가기 전에 타일을 다 받았는지 확인한다. 들어간 다음에 근무를 시작한다.
class IncidentEntryCoordinator(
    private val readyManifestVersion: suspend (incidentId: String) -> Int?,
    private val manifest: suspend (incidentId: String) -> SuriMapApiResponse,
    private val resolveContext: suspend (IncidentContext) -> ResolvedIncidentContext,
    private val startDuty: suspend (IncidentContext) -> Unit
) {
    // 확인하는 동안 사용자가 나갔으면 openScreens에서 취소된다. 이때는 들어가지 않으므로 근무도 시작하지 않는다.
    suspend fun enter(
        context: IncidentContext,
        openScreens: suspend (IncidentContext) -> Unit
    ): IncidentEntryResult {
        if (!hasRequiredTiles(context.incidentId)) {
            return IncidentEntryResult.TilesRequired
        }
        val resolved = resolveContext(context)
        if (resolved.operationalPeriodChanged) {
            return IncidentEntryResult.OperationalPeriodChanged(resolved.context)
        }
        openScreens(resolved.context)
        // 진행 중인 근무를 확인하지 못했을 때도 근무 시작을 기록한다. 서버에 진행 중인 근무가 있으면 새 근무는 만들어지지 않는다.
        if (resolved.activeDutyShift != ActiveDutyShift.Found) {
            // 화면이 열리면 확인 중 화면이 사라지면서 취소되므로, 근무 시작은 취소되지 않게 한다.
            withContext(NonCancellable) { startDuty(resolved.context) }
        }
        return IncidentEntryResult.Entered(resolved.context)
    }

    private suspend fun hasRequiredTiles(incidentId: String): Boolean {
        val readyVersion = readyManifestVersion(incidentId) ?: return false
        val response =
            try {
                manifest(incidentId)
            } catch (_: SuriMapNetworkException) {
                return true
            }
        if (!response.isSuccessful) {
            return response.couldNotCheckManifest() || response.hasNoManifestToDownload()
        }
        // 버전을 읽을 수 없는 응답이면 새 버전을 확인하지 못한 것이다.
        val serverVersion = response.manifestVersionOrNull() ?: return true
        return serverVersion <= readyVersion
    }
}
