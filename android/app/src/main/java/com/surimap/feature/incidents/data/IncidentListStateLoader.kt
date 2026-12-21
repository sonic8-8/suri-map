package com.surimap.feature.incidents.data

import com.surimap.core.incident.IncidentReadRepository
import com.surimap.core.network.SuriMapApiResponse
import com.surimap.core.network.SuriMapNetworkException
import com.surimap.core.operationalperiod.OperationalPeriodReadRepository
import com.surimap.feature.incidents.ui.AssignedIncidentUiModel
import com.surimap.feature.incidents.ui.IncidentListUiState
import com.surimap.feature.incidents.ui.IncidentPackageStatus
import org.json.JSONArray
import org.json.JSONObject

class IncidentListStateLoader(
    private val repository: IncidentReadRepository = IncidentReadRepository(),
    private val policePhoneLabel: String,
    private val accountId: String? = null,
    private val cachedIncidents: suspend (String) -> List<AssignedIncidentUiModel> = { emptyList() },
    private val replaceCachedIncidents: suspend (String, List<AssignedIncidentUiModel>) -> Unit = { _, _ -> },
    private val operationalPeriods: suspend (String) -> SuriMapApiResponse = { incidentId ->
        OperationalPeriodReadRepository().list(incidentId)
    },
    private val packageStatus: suspend (String) -> IncidentPackageStatus = { IncidentPackageStatus.NotInstalled },
    private val localPackageStatus: suspend (String) -> IncidentPackageStatus = { IncidentPackageStatus.NotInstalled }
) {
    suspend fun load(): IncidentListUiState = try {
        val response = repository.list(status = "OPEN")
        when {
            response.isSuccessful -> successState(response.body)
            response.errorCode == "police_phone_not_assigned" ->
                IncidentListUiState.empty(
                    policePhoneLabel = policePhoneLabel,
                    shouldClearIncidentContext = true
                )
            response.errorCode == "incident_closed" ->
                IncidentListUiState.empty(
                    policePhoneLabel = policePhoneLabel,
                    showClosedDialog = true,
                    shouldClearIncidentContext = true
                )
            // 서버 오류가 나도 다 받아 둔 버전으로 들어갈 수 있도록, 통신이 끊겼을 때처럼 저장한 목록을 보여 준다.
            response.statusCode >= 500 -> savedState() ?: errorState()
            else -> errorState()
        }
    } catch (_: SuriMapNetworkException) {
        savedState() ?: IncidentListUiState.offline(policePhoneLabel = policePhoneLabel)
    }

    private suspend fun savedState(): IncidentListUiState? = accountId
        ?.takeIf(String::isNotBlank)
        ?.let { cachedIncidents(it) }
        ?.takeIf { it.isNotEmpty() }
        // 저장한 카드의 설치 상태는 목록을 저장한 때의 값이라, 그 뒤에 다 받은 패키지를 반영하려고 다시 계산한다.
        ?.map { incident -> incident.copy(packageStatus = localPackageStatus(incident.incidentId)) }
        ?.let { IncidentListUiState.stale(policePhoneLabel = policePhoneLabel, incidents = it) }

    private fun errorState(): IncidentListUiState = IncidentListUiState.error(
        policePhoneLabel = policePhoneLabel,
        message = "사건 목록을 불러오지 못했습니다"
    )

    private suspend fun successState(body: String?): IncidentListUiState {
        val incidents = parseIncidents(body)
        accountId
            ?.takeIf(String::isNotBlank)
            ?.let { replaceCachedIncidents(it, incidents) }
        return if (incidents.isEmpty()) {
            IncidentListUiState.empty(policePhoneLabel = policePhoneLabel)
        } else {
            IncidentListUiState.ready(
                policePhoneLabel = policePhoneLabel,
                incidents = incidents
            )
        }
    }

    private suspend fun parseIncidents(body: String?): List<AssignedIncidentUiModel> {
        if (body.isNullOrBlank()) {
            return emptyList()
        }
        val items = parseItems(body)
        return List(items.length()) { index ->
            val item = items.getJSONObject(index)
            val incidentId = item.optString("incidentId").ifBlank { item.optString("id") }
            val currentOpId = item.optString("currentOpId").takeIf(String::isNotBlank)
            val currentOpLabel = item.currentOpLabel()
            val resolvedCurrentOp =
                if (currentOpId == null || currentOpLabel == null) {
                    loadCurrentOp(incidentId)
                } else {
                    null
                }
            AssignedIncidentUiModel(
                incidentId = incidentId,
                currentOpId = currentOpId ?: resolvedCurrentOp?.id,
                currentOpLabel = currentOpLabel ?: resolvedCurrentOp?.label,
                currentDutyShiftId = item.optString("currentDutyShiftId").takeIf(String::isNotBlank),
                title = item.optString("title").userFacingIncidentTitle(incidentId),
                summary = item.incidentSummary(),
                packageStatus = packageStatus(incidentId)
            )
        }
    }

    private fun JSONObject.incidentSummary(): String {
        val missingPerson = optJSONObject("missingPerson")
        val displayName =
            missingPerson
                ?.optString("displayName")
                ?.ifBlank { missingPerson.optString("name") }
                ?.withoutMissingPersonCode()
                .orEmpty()
        val appearance = missingPerson?.optString("appearanceText").orEmpty()
        return listOf(displayName, appearance)
            .filter(String::isNotBlank)
            .joinToString(" · ")
            .ifBlank { "현장 수색 진행 중" }
    }

    private fun JSONObject.currentOpLabel(): String? {
        optString("currentOpLabel").takeIf(String::isNotBlank)?.let { return it }
        optString("opLabel").takeIf(String::isNotBlank)?.let { return it }

        val currentOp =
            optJSONObject("currentOp")
                ?: optJSONObject("currentOperationalPeriod")
        currentOp?.opSequenceLabel()?.let { return it }

        val sequenceNumber =
            optInt("currentOpSequenceNumber", -1).takeIf { it > 0 }
                ?: optInt("currentOperationalPeriodSequenceNumber", -1).takeIf { it > 0 }
        return sequenceNumber?.let { "OP ${it}차" }
    }

    private fun JSONObject.opSequenceLabel(): String? {
        optString("label").takeIf(String::isNotBlank)?.let { return it }
        optString("opLabel").takeIf(String::isNotBlank)?.let { return it }
        val sequenceNumber = optInt("sequenceNumber", -1).takeIf { it > 0 } ?: return null
        return "OP ${sequenceNumber}차"
    }

    private suspend fun loadCurrentOp(incidentId: String): ResolvedCurrentOp? {
        if (incidentId.isBlank()) {
            return null
        }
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

    private fun resolveCurrentOpLabel(items: JSONArray?, currentOpId: String): String? {
        if (items == null) {
            return null
        }
        repeat(items.length()) { index ->
            val item = items.optJSONObject(index) ?: return@repeat
            if (item.optString("id") != currentOpId) {
                return@repeat
            }
            return item.opSequenceLabel()
        }
        return null
    }

    private fun String.userFacingIncidentTitle(incidentId: String): String {
        val cleaned =
            replace(UUID_LIKE_TEXT, "")
                .replace(ZERO_ID_TEXT, "")
                .replace(Regex("""\s*[#·|/-]\s*$"""), "")
                .trim()
        if (cleaned.isBlank() || cleaned == incidentId || UUID_LIKE_TEXT.matches(cleaned)) {
            return "배정 사건"
        }
        return cleaned
    }

    private fun String.withoutMissingPersonCode(): String = replace(MISSING_PERSON_CODE_TEXT, "")
        .replace(Regex("""\s{2,}"""), " ")
        .trim(' ', '·', '-', '_')

    private fun parseItems(body: String): JSONArray {
        val trimmed = body.trim()
        if (trimmed.startsWith("[")) {
            return JSONArray(trimmed)
        }
        return JSONObject(trimmed).optJSONArray("items") ?: JSONArray()
    }

    private companion object {
        val UUID_LIKE_TEXT = Regex("""[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}""")
        val ZERO_ID_TEXT = Regex("""0{4,}""")
        val MISSING_PERSON_CODE_TEXT = Regex("""\b[A-Z]\d+-[가-힣A-Za-z0-9]+-\d+\b""")
    }

    private data class ResolvedCurrentOp(val id: String, val label: String?)
}
