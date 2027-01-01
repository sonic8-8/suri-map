package com.surimap.global.auth;

import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import java.util.UUID;

public interface IncidentAccessPort {

    static IncidentAccessPort denyAll() {
        return (auth, incidentId) -> {
            throw new BusinessException(ErrorCode.INCIDENT_ACCESS_DENIED);
        };
    }

    void checkAccess(SuriMapPrincipal auth, UUID incidentIdOrNull);

    default void checkIncidentAccessBySearchArea(SuriMapPrincipal auth, UUID searchAreaIdOrNull) {
        throw new BusinessException(ErrorCode.INCIDENT_ACCESS_DENIED);
    }
}
