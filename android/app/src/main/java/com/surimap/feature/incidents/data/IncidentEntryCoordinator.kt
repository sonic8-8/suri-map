package com.surimap.feature.incidents.data

import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.network.SuriMapNetworkException
import com.surimap.core.offline.couldNotCheckManifest
import com.surimap.core.offline.hasNoManifestToDownload
import com.surimap.core.offline.manifestVersionOrNull
import com.surimap.ui.navigation.IncidentContext
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

sealed interface IncidentEntryResult {
    data class Entered(val context: IncidentContext) : IncidentEntryResult

    data object TilesRequired : IncidentEntryResult

    // 서버에서 수색 차수가 바뀌었다. 화면을 열지 않고 새 수색 차수로 넘어간 뒤 다시 들어간다.
    data class OperationalPeriodChanged(val context: IncidentContext) : IncidentEntryResult
}

// 사건에 들어가기 전에 타일을 다 받았는지 확인한다. 근무는 사용자가 "수색 시작"을 누를 때 시작된다.
class IncidentEntryCoordinator(
    private val readyManifestVersion: suspend (incidentId: String) -> Int?,
    private val manifest: suspend (incidentId: String) -> SuriMapApiResponse,
    private val resolveContext: suspend (IncidentContext) -> ResolvedIncidentContext,
    // 다 받은 버전이 있을 때만 서버 응답을 기다리는 동안 가린 지도를 미리 준비하게 한다. 들어가도 된다는 뜻은 아니다.
    private val onReadyVersionFound: () -> Unit = {}
) {
    suspend fun enter(context: IncidentContext, openScreens: suspend (IncidentContext) -> Unit): IncidentEntryResult {
        val readyVersion = readyManifestVersion(context.incidentId) ?: return IncidentEntryResult.TilesRequired
        onReadyVersionFound()
        // 화면을 여는 데 두 응답이 모두 필요하므로 동시에 요청한다. 화면은 타일을 확인한 뒤에만 연다.
        // 가린 지도를 만드는 동안 main thread가 막혀도 요청이 늦어지지 않도록 바로 시작한다.
        val resolved =
            coroutineScope {
                val resolving = async(start = CoroutineStart.UNDISPATCHED) { resolveContext(context) }
                if (hasRequiredTiles(context.incidentId, readyVersion)) {
                    resolving.await()
                } else {
                    resolving.cancel()
                    null
                }
            } ?: return IncidentEntryResult.TilesRequired
        if (resolved.operationalPeriodChanged) {
            return IncidentEntryResult.OperationalPeriodChanged(resolved.context)
        }
        openScreens(resolved.context)
        return IncidentEntryResult.Entered(resolved.context)
    }

    private suspend fun hasRequiredTiles(incidentId: String, readyVersion: Int): Boolean {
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
