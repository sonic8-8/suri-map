package com.surimap.feature.search.data

import com.surimap.core.database.OutboxDao
import com.surimap.core.database.SearchRecordingStateDao
import com.surimap.core.database.SearchRecordingStateEntity
import com.surimap.core.operationalperiod.ActiveDuty
import com.surimap.core.operationalperiod.ActiveDutyStore
import com.surimap.feature.handover.data.DutyShiftLocalRecorder
import com.surimap.feature.handover.data.DutyShiftWriteContext
import com.surimap.feature.handover.data.DutyShiftWriteResult
import com.surimap.feature.incidents.data.ActiveDutyShift
import com.surimap.feature.incidents.data.ResolvedIncidentContext
import com.surimap.ui.navigation.IncidentContext

sealed interface SearchStartResult {
    data class Started(val duty: ActiveDuty, val searchPathId: String) : SearchStartResult

    data object OnDutyInOtherIncident : SearchStartResult

    data object Blocked : SearchStartResult
}

// 근무와 수색 경로를 함께 시작하고 함께 끝낸다. 사건에 들어갈 때 근무 중인지도 여기에서 정한다.
class SearchDutyCoordinator(
    private val activeDuties: ActiveDutyStore,
    private val outboxDao: OutboxDao,
    private val searchRecordingStateDao: SearchRecordingStateDao,
    private val dutyShiftRecorder: DutyShiftLocalRecorder,
    private val searchPathRecorder: SearchPathLocalRecorder,
    private val stopLocationRecording: suspend () -> Unit,
    private val resolveContext: suspend (IncidentContext) -> ResolvedIncidentContext
) {
    suspend fun resolve(context: IncidentContext, accountId: String?): ResolvedIncidentContext {
        // 서버에 요청한 뒤에 확인하면 그 사이에 전송된 근무 요청이 응답에 빠진 것을 알 수 없으므로 먼저 확인한다.
        val unsentDutyRequest = hasUnsentDutyRequest(context.incidentId, context.currentOpId, accountId)
        val resolved = resolveContext(context)
        val duty =
            if (accountId.isNullOrBlank() || resolved.operationalPeriodChanged) {
                null
            } else {
                currentDuty(resolved, accountId, unsentDutyRequest)
            }
        return resolved.copy(
            context = resolved.context.copy(currentDutyShiftId = duty?.dutyShiftId, onDuty = duty != null)
        )
    }

    // "수색 시작"으로 시작한 근무가 서버에 저장됐으면 근무 ID와 함께 돌려준다.
    suspend fun savedDuty(context: IncidentContext, accountId: String?): ActiveDuty? {
        if (accountId.isNullOrBlank() || hasUnsentDutyRequest(context.incidentId, context.currentOpId, accountId)) {
            return null
        }
        val saved = resolve(context, accountId).context
        val opId = saved.currentOpId ?: return null
        return saved.currentDutyShiftId?.let { ActiveDuty(saved.incidentId, opId, it) }
    }

    suspend fun startSearch(context: DutyShiftWriteContext): SearchStartResult {
        val incidentId = context.incidentId?.takeIf(String::isNotBlank) ?: return SearchStartResult.Blocked
        val opId = context.opId?.takeIf(String::isNotBlank) ?: return SearchStartResult.Blocked
        val accountId = context.accountId?.takeIf(String::isNotBlank) ?: return SearchStartResult.Blocked
        val stored = activeDuties.find(accountId)
        if (stored != null && stored.incidentId != incidentId && isStillOnDuty(stored, accountId)) {
            return SearchStartResult.OnDutyInOtherIncident
        }
        val current = stored?.takeIf { it.isOf(incidentId, opId) }
        if (current == null) {
            if (dutyShiftRecorder.start(context) !is DutyShiftWriteResult.Enqueued) {
                return SearchStartResult.Blocked
            }
            activeDuties.save(accountId, ActiveDuty(incidentId, opId))
        }
        val path = searchPathRecorder.start(context.toSearchPathWriteContext())
        val searchPathId =
            (path as? SearchPathWriteResult.Enqueued)?.entityId ?: return SearchStartResult.Blocked
        return SearchStartResult.Started(current ?: ActiveDuty(incidentId, opId), searchPathId)
    }

    // 남은 좌표 묶음, 수색 경로 종료, 근무 종료 순서로 저장해야 서버에서 근무가 끝나기 전에 기록이 모두 저장된다.
    suspend fun endDuty(context: DutyShiftWriteContext): DutyShiftWriteResult {
        val incidentId = context.incidentId?.takeIf(String::isNotBlank) ?: return DutyShiftWriteResult.Blocked
        val accountId = context.accountId?.takeIf(String::isNotBlank) ?: return DutyShiftWriteResult.Blocked
        if (context.dutyShiftId.isNullOrBlank()) {
            return DutyShiftWriteResult.Blocked
        }
        stopLocationRecording()
        recordingOf(accountId, incidentId, context.opId)?.let { recording ->
            searchPathRecorder.end(context.toSearchPathWriteContext(), recording.searchPathId)
        }
        val result = dutyShiftRecorder.end(context)
        if (result is DutyShiftWriteResult.Enqueued && activeDuties.find(accountId)?.incidentId == incidentId) {
            activeDuties.clear(accountId)
        }
        return result
    }

    private suspend fun currentDuty(
        resolved: ResolvedIncidentContext,
        accountId: String,
        unsentDutyRequest: Boolean
    ): ActiveDuty? {
        val context = resolved.context
        val opId = context.currentOpId ?: return null
        val stored = activeDuties.find(accountId)
        val storedHere = stored?.takeIf { it.isOf(context.incidentId, opId) }
        // 전송하지 않은 근무 시작이나 종료는 서버 응답에 없으므로 업무폰에 저장한 근무를 따른다.
        if (unsentDutyRequest) {
            return storedHere
        }
        return when (resolved.activeDutyShift) {
            ActiveDutyShift.Found ->
                ActiveDuty(context.incidentId, opId, context.currentDutyShiftId)
                    .also { activeDuties.save(accountId, it) }

            ActiveDutyShift.None -> {
                if (stored?.incidentId == context.incidentId) {
                    activeDuties.clear(accountId)
                }
                null
            }

            ActiveDutyShift.Unknown ->
                storedHere
                    ?: recordingOf(accountId, context.incidentId, opId)
                        ?.let { ActiveDuty(context.incidentId, opId, context.currentDutyShiftId) }
                        ?.also { activeDuties.save(accountId, it) }
        }
    }

    // 다른 사건이 종료되거나 새 수색 차수가 열려 서버에서 근무가 이미 끝났으면 근무 중이 아니다.
    private suspend fun isStillOnDuty(duty: ActiveDuty, accountId: String): Boolean {
        if (hasUnsentDutyRequest(duty.incidentId, duty.opId, accountId)) {
            return true
        }
        val resolved = resolveContext(IncidentContext(duty.incidentId, duty.opId))
        return !resolved.operationalPeriodChanged && resolved.activeDutyShift != ActiveDutyShift.None
    }

    private suspend fun hasUnsentDutyRequest(incidentId: String, opId: String?, accountId: String?): Boolean =
        !accountId.isNullOrBlank() && outboxDao.countUnresolvedDutyShiftRows(incidentId, opId, accountId) > 0

    private suspend fun recordingOf(accountId: String, incidentId: String, opId: String?): SearchRecordingStateEntity? =
        searchRecordingStateDao.find(accountId, incidentId)
            ?.takeIf { it.opId == opId && it.lifecycleStatus != "STOPPED" }

    private fun ActiveDuty.isOf(incidentId: String, opId: String): Boolean =
        this.incidentId == incidentId && this.opId == opId

    private fun DutyShiftWriteContext.toSearchPathWriteContext() = SearchPathWriteContext(
        incidentId = incidentId,
        opId = opId,
        accountId = accountId,
        policePhoneId = policePhoneId
    )
}
