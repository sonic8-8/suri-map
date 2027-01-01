package com.surimap.domain.marker;

import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Service가 조회한 값으로 공통 권한 조건을 검사한다. DB 조회와 마커 변경은 하지 않는다. */
@Component
public class MarkerWriteAccessValidator {

    public void validateCreateAccess(
            MarkerWriteAccessData accessData, UUID requestedOpId, Instant clientTs) {
        validateOpenIncident(accessData, clientTs);
        validateOpOfIncident(accessData, requestedOpId);
        validateAccountAssignment(accessData);
        validateDutyShift(accessData.getDutyShiftId());
    }

    public void validateUploadBeforeMarkerCreationAccess(
            MarkerWriteAccessData accessData, UUID requestedOpId, Instant clientTs) {
        // 생성 전 사진 업로드는 마커 생성과 달리, 수색 차수를 사건 상태보다 먼저 검사한다.
        validateOpOfIncident(accessData, requestedOpId);
        validateOpenIncident(accessData, clientTs);
        validateAccountAssignment(accessData);
        validateDutyShift(accessData.getDutyShiftId());
    }

    public void validateIncidentAccess(MarkerWriteAccessData accessData, Instant clientTs) {
        validateOpenIncident(accessData, clientTs);
        validateAccountAssignment(accessData);
    }

    public void validatePhotoAccess(
            MarkerWriteAccessData accessData, UUID markerOpId, Instant clientTs) {
        // 기존 마커의 사진은 생성과 달리, 배정 여부를 수색 차수보다 먼저 검사한다.
        validateIncidentAccess(accessData, clientTs);
        validateOpOfIncident(accessData, markerOpId);
        validateDutyShift(accessData.getDutyShiftId());
    }

    private void validateOpenIncident(MarkerWriteAccessData accessData, Instant clientTs) {
        if ("OPEN".equals(accessData.getIncidentStatus())
                || accessData.isIncidentClosedAtOrAfter(clientTs)) {
            return;
        }
        if ("CLOSED".equals(accessData.getIncidentStatus())) {
            throw new BusinessException(ErrorCode.INCIDENT_CLOSED);
        }
        throw new BusinessException(ErrorCode.INCIDENT_ACCESS_DENIED);
    }

    // 수색 차수가 바뀐 줄 모르고 남긴 기록도 받도록, 사건의 이전 수색 차수도 허용한다.
    private void validateOpOfIncident(MarkerWriteAccessData accessData, UUID requestedOpId) {
        if (requestedOpId == null || accessData.getCurrentOpId() == null) {
            throw new BusinessException(ErrorCode.OP_REQUIRED);
        }
        if (!accessData.isRequestedOpInIncident()) {
            throw new BusinessException(ErrorCode.OP_MISMATCH);
        }
    }

    private void validateAccountAssignment(MarkerWriteAccessData accessData) {
        if (accessData.getActiveAssignmentCount() == 0) {
            throw new BusinessException(ErrorCode.TEAM_NOT_ASSIGNED);
        }
        if (accessData.getActiveIncidentAssignmentCount() == 0) {
            throw new BusinessException(ErrorCode.INCIDENT_ACCESS_DENIED);
        }
    }

    private void validateDutyShift(UUID dutyShiftId) {
        if (dutyShiftId == null) {
            throw new BusinessException(ErrorCode.POLICE_PHONE_NOT_ASSIGNED);
        }
    }
}
