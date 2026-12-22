package com.surimap.core.operationalperiod

import android.content.Context
import org.json.JSONObject

private const val PREFS_NAME = "suri_map_active_duty"

// 근무 시작 요청이 서버에 저장되기 전에는 dutyShiftId가 null이다.
data class ActiveDuty(val incidentId: String, val opId: String, val dutyShiftId: String? = null)

// 한 계정은 한 번에 한 사건에서만 근무하므로 업무폰에는 계정마다 진행 중인 근무를 하나만 저장한다.
class ActiveDutyStore(context: Context) {
    private val sharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun find(accountId: String): ActiveDuty? {
        val json =
            sharedPreferences.getString(accountId, null)
                ?.let { body -> runCatching { JSONObject(body) }.getOrNull() }
                ?: return null
        return ActiveDuty(
            incidentId = json.optString("incidentId").takeIf(String::isNotBlank) ?: return null,
            opId = json.optString("opId").takeIf(String::isNotBlank) ?: return null,
            dutyShiftId = json.optString("dutyShiftId").takeIf(String::isNotBlank)
        )
    }

    fun save(accountId: String, duty: ActiveDuty) {
        val body =
            JSONObject()
                .put("incidentId", duty.incidentId)
                .put("opId", duty.opId)
                .put("dutyShiftId", duty.dutyShiftId)
                .toString()
        sharedPreferences.edit().putString(accountId, body).apply()
    }

    fun clear(accountId: String) {
        sharedPreferences.edit().remove(accountId).apply()
    }
}
