package com.surimap.app.controller.offlinepackage;

import com.surimap.app.controller.offlinepackage.response.OfflinePackageManifestResponse;
import com.surimap.app.service.offlinepackage.OfflinePackageService;
import com.surimap.common.auth.SuriMapAuthentication;
import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/incidents/{incidentId}/offline-package")
public class OfflinePackageController {

    private final OfflinePackageService service;

    public OfflinePackageController(OfflinePackageService service) {
        this.service = service;
    }

    @GetMapping("/manifest")
    public ResponseEntity<OfflinePackageManifestResponse> manifest(
            @PathVariable String incidentId,
            @RequestParam(value = "policePhoneId", required = false) String policePhoneId) {
        return ResponseEntity.ok(
                OfflinePackageManifestResponse.from(
                        service.manifestWithIncidentAccess(
                                incidentId, policePhoneId, currentAuthentication())));
    }

    private static SuriMapAuthentication currentAuthentication() {
        if (SecurityContextHolder.getContext().getAuthentication()
                instanceof SuriMapAuthentication authentication) {
            return authentication;
        }
        throw new BusinessException(ErrorCode.INCIDENT_ACCESS_DENIED);
    }
}
