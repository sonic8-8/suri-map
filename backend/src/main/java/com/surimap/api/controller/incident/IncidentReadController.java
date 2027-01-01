package com.surimap.api.controller.incident;

import com.surimap.api.controller.incident.response.IncidentDetailResponse;
import com.surimap.api.controller.incident.response.IncidentListResponse;
import com.surimap.api.controller.incident.response.MissingPersonPhotoUrl;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.RequireChannel;
import com.surimap.global.auth.IncidentIdSource;
import com.surimap.global.auth.RequireIncidentAccess;
import com.surimap.global.auth.SuriMapPrincipal;
import com.surimap.incident.service.IncidentReadQueryService;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** S1-1 사건 목록·상세 public read endpoint. 목록은 active 전용이고 상세는 terminal CLOSED도 노출한다. */
@RestController
@RequestMapping("/api/incidents")
public class IncidentReadController {

    private final IncidentReadQueryService incidentReadQueryService;
    private final MissingPersonPhotoUrl missingPersonPhotoUrl;

    public IncidentReadController(
            IncidentReadQueryService incidentReadQueryService,
            MissingPersonPhotoUrl missingPersonPhotoUrl) {
        this.incidentReadQueryService = incidentReadQueryService;
        this.missingPersonPhotoUrl = missingPersonPhotoUrl;
    }

    @GetMapping
    @RequireChannel({Channel.APP, Channel.WEB})
    public ResponseEntity<IncidentListResponse> listActiveIncidents(
            @RequestParam(value = "status", required = false) String status) {
        var auth = currentAuthentication();
        return ResponseEntity.ok(
                IncidentListResponse.from(
                        incidentReadQueryService.findActiveIncidents(auth, status)));
    }

    @GetMapping("/{incidentId}")
    @RequireChannel({Channel.APP, Channel.WEB})
    @RequireIncidentAccess(IncidentIdSource.PATH)
    public ResponseEntity<IncidentDetailResponse> getIncidentDetail(@PathVariable UUID incidentId) {
        var auth = currentAuthentication();
        // 접근 범위는 service SQL의 incident_assignment 필터로 좁히고, CLOSED는 sanitized DTO만 반환한다.
        return incidentReadQueryService
                .findIncidentDetail(incidentId, auth)
                .map(detail -> IncidentDetailResponse.from(detail, missingPersonPhotoUrl))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private SuriMapPrincipal currentAuthentication() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof SuriMapPrincipal suriMapAuthentication) {
            return suriMapAuthentication;
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
}
