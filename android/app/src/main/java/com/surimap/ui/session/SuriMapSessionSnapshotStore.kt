package com.surimap.ui.session

import android.content.Context
import com.surimap.feature.search.data.SearchMapSessionContext
import com.surimap.ui.navigation.IncidentContext
import com.surimap.ui.navigation.PolicePhoneContext
import com.surimap.ui.navigation.accountIdClaim
import org.json.JSONObject

private const val PREFS_NAME = "suri_map_session_snapshot"
private const val PREFS_KEY = "snapshot"

data class SuriMapSessionSnapshot(
    val incidentId: String? = null,
    val currentOpId: String? = null,
    val currentDutyShiftId: String? = null,
    val onDuty: Boolean = false,
    val policePhoneId: String? = null,
    val accountId: String? = null,
    val apiBaseUrl: String? = null,
    val tileBaseUrl: String? = null,
    val objectStorageBaseUrl: String? = null
) {
    fun toSearchMapSessionContext(): SearchMapSessionContext? {
        val normalizedIncidentId = incidentId?.takeIf(String::isNotBlank) ?: return null
        return SearchMapSessionContext(
            incidentId = normalizedIncidentId,
            currentOpId = currentOpId?.takeIf(String::isNotBlank),
            currentDutyShiftId = currentDutyShiftId?.takeIf(String::isNotBlank),
            policePhoneId = policePhoneId?.takeIf(String::isNotBlank),
            apiBaseUrl = apiBaseUrl?.takeIf(String::isNotBlank),
            objectStorageBaseUrl = objectStorageBaseUrl?.takeIf(String::isNotBlank)
        )
    }

    fun toPolicePhoneContext(
        accessToken: String? = null,
        accessTokenExpiresAtEpochMs: Long? = null,
        idToken: String? = null
    ): PolicePhoneContext? {
        val normalizedPolicePhoneId = policePhoneId?.takeIf(String::isNotBlank) ?: return null
        val normalizedApiBaseUrl = apiBaseUrl?.takeIf(String::isNotBlank) ?: return null
        val normalizedTileBaseUrl = tileBaseUrl?.takeIf(String::isNotBlank) ?: normalizedApiBaseUrl
        val normalizedObjectStorageBaseUrl =
            objectStorageBaseUrl?.takeIf(String::isNotBlank) ?: normalizedApiBaseUrl
        val snapshotAccountId = accountId?.takeIf(String::isNotBlank)
        val tokenAccountId = accessToken.accountIdClaim()
        val tokenMatchesSnapshot = snapshotAccountId == null || snapshotAccountId == tokenAccountId
        val restoredAccessToken = accessToken?.takeIf(String::isNotBlank)?.takeIf { tokenMatchesSnapshot }
        return PolicePhoneContext(
            policePhoneId = normalizedPolicePhoneId,
            apiBaseUrl = normalizedApiBaseUrl,
            tileBaseUrl = normalizedTileBaseUrl,
            objectStorageBaseUrl = normalizedObjectStorageBaseUrl,
            accessToken = restoredAccessToken,
            accessTokenExpiresAtEpochMs = accessTokenExpiresAtEpochMs?.takeIf { restoredAccessToken != null },
            accountId = snapshotAccountId ?: tokenAccountId,
            idToken = idToken?.takeIf { restoredAccessToken != null }
        )
    }

    fun toIncidentContext(): IncidentContext? {
        val normalizedIncidentId = incidentId?.takeIf(String::isNotBlank) ?: return null
        return IncidentContext(
            incidentId = normalizedIncidentId,
            currentOpId = currentOpId?.takeIf(String::isNotBlank),
            currentDutyShiftId = currentDutyShiftId?.takeIf(String::isNotBlank),
            onDuty = onDuty
        )
    }

    fun isEmpty(): Boolean = incidentId.isNullOrBlank() &&
        currentOpId.isNullOrBlank() &&
        currentDutyShiftId.isNullOrBlank() &&
        policePhoneId.isNullOrBlank() &&
        accountId.isNullOrBlank() &&
        apiBaseUrl.isNullOrBlank() &&
        tileBaseUrl.isNullOrBlank() &&
        objectStorageBaseUrl.isNullOrBlank()

    fun toJson(): String = JSONObject()
        .put("incidentId", incidentId)
        .put("currentOpId", currentOpId)
        .put("currentDutyShiftId", currentDutyShiftId)
        .put("onDuty", onDuty)
        .put("policePhoneId", policePhoneId)
        .put("accountId", accountId)
        .put("apiBaseUrl", apiBaseUrl)
        .put("tileBaseUrl", tileBaseUrl)
        .put("objectStorageBaseUrl", objectStorageBaseUrl)
        .toString()

    companion object {
        fun from(incidentContext: IncidentContext?, policePhoneContext: PolicePhoneContext?): SuriMapSessionSnapshot? {
            val snapshot =
                SuriMapSessionSnapshot(
                    incidentId = incidentContext?.incidentId?.takeIf(String::isNotBlank),
                    currentOpId = incidentContext?.currentOpId?.takeIf(String::isNotBlank),
                    currentDutyShiftId = incidentContext?.currentDutyShiftId?.takeIf(String::isNotBlank),
                    onDuty = incidentContext?.onDuty == true,
                    policePhoneId = policePhoneContext?.policePhoneId?.takeIf(String::isNotBlank),
                    accountId = policePhoneContext?.accountId?.takeIf(String::isNotBlank),
                    apiBaseUrl = policePhoneContext?.apiBaseUrl?.takeIf(String::isNotBlank),
                    tileBaseUrl = policePhoneContext?.tileBaseUrl?.takeIf(String::isNotBlank),
                    objectStorageBaseUrl = policePhoneContext?.objectStorageBaseUrl?.takeIf(String::isNotBlank)
                )
            return snapshot.takeUnless(SuriMapSessionSnapshot::isEmpty)
        }

        fun fromJson(body: String): SuriMapSessionSnapshot? {
            val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
            return SuriMapSessionSnapshot(
                incidentId = json.optString("incidentId").takeIf(String::isNotBlank),
                currentOpId = json.optString("currentOpId").takeIf(String::isNotBlank),
                currentDutyShiftId = json.optString("currentDutyShiftId").takeIf(String::isNotBlank),
                onDuty = json.optBoolean("onDuty"),
                policePhoneId = json.optString("policePhoneId").takeIf(String::isNotBlank),
                accountId = json.optString("accountId").takeIf(String::isNotBlank),
                apiBaseUrl = json.optString("apiBaseUrl").takeIf(String::isNotBlank),
                tileBaseUrl = json.optString("tileBaseUrl").takeIf(String::isNotBlank),
                objectStorageBaseUrl = json.optString("objectStorageBaseUrl").takeIf(String::isNotBlank)
            ).takeUnless(SuriMapSessionSnapshot::isEmpty)
        }
    }
}

class SuriMapSessionSnapshotStore(context: Context) {
    private val sharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): SuriMapSessionSnapshot? {
        val body = sharedPreferences.getString(PREFS_KEY, null) ?: return null
        return SuriMapSessionSnapshot.fromJson(body)
    }

    fun save(incidentContext: IncidentContext?, policePhoneContext: PolicePhoneContext?) {
        val snapshot = SuriMapSessionSnapshot.from(incidentContext, policePhoneContext)
        if (snapshot == null) {
            clear()
            return
        }
        sharedPreferences.edit().putString(PREFS_KEY, snapshot.toJson()).apply()
    }

    // 화면이 없는 동안 수색 차수가 바뀌어도 다음에 앱을 열면 새 수색 차수로 들어가도록 저장한 사건의 수색 차수를 바꾼다.
    // 저장한 사건이 아니거나 저장한 수색 차수가 전환의 이전 수색 차수(fromOpId)가 아니면 바꾸지 않고 false를 돌려준다.
    // 그래서 늦게 온 앞 전환의 메시지로는 저장한 세션이 이전 수색 차수로 되돌아가지 않는다.
    fun moveToOperationalPeriod(incidentId: String, opId: String, fromOpId: String?): Boolean {
        val snapshot =
            load()?.takeIf {
                it.incidentId == incidentId && it.currentOpId == fromOpId && it.currentOpId != opId
            } ?: return false
        val moved = snapshot.copy(currentOpId = opId, currentDutyShiftId = null, onDuty = false)
        sharedPreferences.edit().putString(PREFS_KEY, moved.toJson()).apply()
        return true
    }

    fun clear() {
        sharedPreferences.edit().remove(PREFS_KEY).apply()
    }
}
