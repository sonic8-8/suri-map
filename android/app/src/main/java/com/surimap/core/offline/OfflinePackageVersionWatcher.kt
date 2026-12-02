package com.surimap.core.offline

import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.network.SuriMapNetworkException
import org.json.JSONException
import org.json.JSONObject

// 사건 화면을 쓰는 동안 manifest 버전이 올랐는지 확인한다. 올랐으면 백그라운드 다운로드를 예약한다.
class OfflinePackageVersionWatcher(
    private val readyManifestVersion: suspend () -> Int?,
    private val mapRevisions: suspend () -> SuriMapApiResponse,
    private val manifest: suspend () -> SuriMapApiResponse,
    private val scheduleDownload: suspend () -> Unit
) {
    private var checkedRevision: String? = null

    suspend fun check() {
        try {
            // manifest 응답에는 타일 목록이 모두 들어 있어 크므로, manifest가 바뀌었을 때만 받는다.
            val revision = mapRevisions().manifestRevision() ?: return
            if (revision == checkedRevision) {
                return
            }
            val serverVersion = manifest().manifestVersionOrNull() ?: return
            if (serverVersion > (readyManifestVersion() ?: 0)) {
                scheduleDownload()
            } else {
                checkedRevision = revision
            }
        } catch (_: SuriMapNetworkException) {
            return
        }
    }

    // 서버의 initial_markers revision은 manifest가 바뀌면 함께 바뀐다.
    private fun SuriMapApiResponse.manifestRevision(): String? {
        val json = body?.takeIf { isSuccessful && it.isNotBlank() } ?: return null
        return try {
            val sources = JSONObject(json).optJSONArray("sources") ?: return null
            (0 until sources.length())
                .map(sources::getJSONObject)
                .firstOrNull { it.optString("source") == "initial_markers" }
                ?.optString("revision")
                ?.takeIf(String::isNotBlank)
        } catch (_: JSONException) {
            null
        }
    }
}
