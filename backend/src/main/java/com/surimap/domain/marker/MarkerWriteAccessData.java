package com.surimap.domain.marker;

import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 마커 권한 검사를 위해 조회한 사건, 배정, 근무 정보다. 허용 여부는 Validator가 판단한다. */
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class MarkerWriteAccessData {

    private String incidentStatus;
    private Instant incidentClosedAt;
    private UUID currentOpId;
    private int activeAssignmentCount;
    private int activeIncidentAssignmentCount;
    private boolean requestedOpInIncident;
    private UUID dutyShiftId;

    public boolean isIncidentClosed() {
        return "CLOSED".equals(incidentStatus);
    }

    public boolean isIncidentClosedAtOrAfter(Instant clientTs) {
        return isIncidentClosed()
                && incidentClosedAt != null
                && clientTs != null
                && !clientTs.isAfter(incidentClosedAt);
    }
}
