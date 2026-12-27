package com.surimap.feature.incidents.data

import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.operationalperiod.DutyShiftQuery
import com.surimap.core.operationalperiod.DutyShiftRepository
import com.surimap.core.operationalperiod.OperationalPeriodReadRepository
import com.surimap.feature.incidents.ui.AssignedIncidentUiModel
import com.surimap.ui.navigation.IncidentContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

enum class ActiveDutyShift {
    Found,
    None,
    Unknown
}

data class ResolvedIncidentContext(
    val context: IncidentContext,
    val activeDutyShift: ActiveDutyShift,
    // 저장한 수색 차수가 서버의 현재 수색 차수와 다르면 true다. context에는 서버의 현재 수색 차수가 담긴다.
    val operationalPeriodChanged: Boolean = false
)

class IncidentSessionContextResolver(
    private val operationalPeriods: suspend (String) -> SuriMapApiResponse = { incidentId ->
        OperationalPeriodReadRepository().list(incidentId)
    },
    private val dutyShifts: suspend (DutyShiftQuery) -> SuriMapApiResponse = { query ->
        DutyShiftRepository().listDutyShifts(query)
    }
) {
    suspend fun resolve(
        incident: AssignedIncidentUiModel,
        policePhoneId: String? = null,
        accountId: String? = null
    ): IncidentContext = resolve(
        currentContext = incident.toIncidentContext(),
        policePhoneId = policePhoneId,
        accountId = accountId
    ).context

    suspend fun resolve(
        currentContext: IncidentContext,
        policePhoneId: String?,
        accountId: String?
    ): ResolvedIncidentContext = coroutineScope {
        val storedOpId = currentContext.currentOpId?.takeIf(String::isNotBlank)
        // 저장한 수색 차수가 있으면 두 목록을 동시에 요청한다. 수색 차수가 바뀌었으면 이 근무 목록은 쓰지 않는다.
        val storedOpDutyShifts =
            storedOpId?.let { opId ->
                async { loadActiveDutyShifts(currentContext.incidentId, opId, policePhoneId, accountId) }
            }
        val resolvedCurrentOp = loadCurrentOp(currentContext.incidentId)
        // FCM을 받지 못해도 들어갈 때 서버에서 수색 차수가 바뀐 것을 알면 새 수색 차수로 넘어간다.
        if (resolvedCurrentOp != null && storedOpId != null && storedOpId != resolvedCurrentOp.id) {
            storedOpDutyShifts?.cancel()
            return@coroutineScope ResolvedIncidentContext(
                context =
                IncidentContext(
                    incidentId = currentContext.incidentId,
                    currentOpId = resolvedCurrentOp.id,
                    currentOpLabel = resolvedCurrentOp.label
                ),
                activeDutyShift = ActiveDutyShift.Unknown,
                operationalPeriodChanged = true
            )
        }
        val currentOpId = storedOpId ?: resolvedCurrentOp?.id
        val currentOpLabel = currentContext.currentOpLabel?.takeIf(String::isNotBlank) ?: resolvedCurrentOp?.label
        val opContext =
            if (currentOpId != null || currentOpLabel != null) {
                currentContext.copy(
                    currentOpId = currentOpId,
                    currentOpLabel = currentOpLabel
                )
            } else {
                currentContext
            }
        val pendingDutyShifts =
            storedOpDutyShifts
                ?: async { loadActiveDutyShifts(currentContext.incidentId, currentOpId, policePhoneId, accountId) }
        val dutyShifts = pendingDutyShifts.await()
            ?: return@coroutineScope ResolvedIncidentContext(opContext, ActiveDutyShift.Unknown)
        val dutyShiftId = activeDutyShiftId(dutyShifts)
            ?: return@coroutineScope ResolvedIncidentContext(
                opContext.copy(currentDutyShiftId = null),
                ActiveDutyShift.None
            )
        ResolvedIncidentContext(
            opContext.copy(currentDutyShiftId = dutyShiftId),
            ActiveDutyShift.Found
        )
    }

    private suspend fun loadCurrentOp(incidentId: String): ResolvedCurrentOp? {
        val response = runCatching { operationalPeriods(incidentId) }.getOrNull() ?: return null
        if (!response.isSuccessful || response.body.isNullOrBlank()) {
            return null
        }
        return runCatching {
            val json = JSONObject(response.body)
            val currentOpId = json.optString("currentOpId").takeIf(String::isNotBlank) ?: return@runCatching null
            ResolvedCurrentOp(
                id = currentOpId,
                label = resolveCurrentOpLabel(json.optJSONArray("items"), currentOpId)
            )
        }.getOrNull()
    }

    private suspend fun loadActiveDutyShifts(
        incidentId: String,
        opId: String?,
        policePhoneId: String?,
        accountId: String?
    ): JSONArray? {
        val normalizedOpId = opId?.takeIf(String::isNotBlank) ?: return null
        if (policePhoneId.isNullOrBlank()) return null
        val normalizedAccountId = accountId?.takeIf(String::isNotBlank) ?: return null
        val response =
            runCatching {
                dutyShifts(
                    DutyShiftQuery(
                        incidentId = incidentId,
                        opId = normalizedOpId,
                        accountId = normalizedAccountId,
                        status = "ACTIVE"
                    )
                )
            }.getOrNull() ?: return null
        if (!response.isSuccessful || response.body.isNullOrBlank()) {
            return null
        }
        return runCatching { JSONObject(response.body).optJSONArray("items") ?: JSONArray() }.getOrNull()
    }

    private fun activeDutyShiftId(items: JSONArray): String? {
        repeat(items.length()) { index ->
            val item = items.optJSONObject(index) ?: return@repeat
            val status = item.optString("status")
            if (status.isBlank() || status.equals("ACTIVE", ignoreCase = true)) {
                val dutyShiftId = item.optString("id")
                    .ifBlank { item.optString("dutyShiftId") }
                if (dutyShiftId.isNotBlank()) {
                    return dutyShiftId
                }
            }
        }
        return null
    }

    private fun resolveCurrentOpLabel(items: JSONArray?, currentOpId: String): String? {
        if (items == null) {
            return null
        }
        repeat(items.length()) { index ->
            val item = items.optJSONObject(index) ?: return@repeat
            if (item.optString("id") != currentOpId) {
                return@repeat
            }
            val sequenceNumber = item.optInt("sequenceNumber", -1)
            if (sequenceNumber > 0) {
                return "OP ${sequenceNumber}차"
            }
        }
        return null
    }

    private data class ResolvedCurrentOp(val id: String, val label: String?)
}
