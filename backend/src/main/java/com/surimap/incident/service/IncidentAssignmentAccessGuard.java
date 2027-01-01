package com.surimap.incident.service;

import com.surimap.common.auth.guard.TeamNotAssignedException;
import com.surimap.global.auth.IncidentAccessPort;
import com.surimap.global.auth.SuriMapPrincipal;
import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import com.surimap.incident.repository.IncidentReadMapper;
import com.surimap.maparea.SearchAreaMapper;
import com.surimap.maparea.SearchAreaReadRecord;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class IncidentAssignmentAccessGuard implements IncidentAccessPort {

    private final IncidentReadMapper incidentReadMapper;
    private final SearchAreaMapper searchAreaMapper;
    private final IncidentAccessService incidentAccessService;

    public IncidentAssignmentAccessGuard(
            IncidentReadMapper incidentReadMapper,
            SearchAreaMapper searchAreaMapper,
            IncidentAccessService incidentAccessService) {
        this.incidentReadMapper = incidentReadMapper;
        this.searchAreaMapper = searchAreaMapper;
        this.incidentAccessService = incidentAccessService;
    }

    @Override
    public void checkAccess(SuriMapPrincipal auth, UUID incidentIdOrNull) {
        if (incidentReadMapper.countActiveAssignmentsByAccountId(
                        UUID.fromString(auth.getAccountId()))
                == 0) {
            throw new TeamNotAssignedException();
        }
        if (incidentIdOrNull == null) {
            throw new BusinessException(ErrorCode.INCIDENT_ACCESS_DENIED);
        }
        incidentAccessService.requireIncidentAccess(incidentIdOrNull, auth);
    }

    @Override
    public void checkIncidentAccessBySearchArea(SuriMapPrincipal auth, UUID searchAreaIdOrNull) {
        UUID incidentIdOrNull =
                searchAreaIdOrNull == null
                        ? null
                        : searchAreaMapper
                                .findById(searchAreaIdOrNull)
                                .map(SearchAreaReadRecord::incidentId)
                                .orElse(null);
        checkAccess(auth, incidentIdOrNull);
    }
}
