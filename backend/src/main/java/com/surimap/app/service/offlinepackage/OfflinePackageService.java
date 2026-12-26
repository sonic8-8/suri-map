package com.surimap.app.service.offlinepackage;

import com.surimap.app.service.offlinepackage.response.OfflinePackageManifestServiceResponse;
import com.surimap.common.auth.SuriMapAuthentication;
import com.surimap.global.auth.PolicePhoneIdFormat;
import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import com.surimap.global.event.EventPublishRequest;
import com.surimap.incident.service.IncidentAccessService;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OfflinePackageService {

    private final OfflinePackageRepository repository;
    private final IncidentAccessService incidentAccessService;

    public OfflinePackageService(
            OfflinePackageRepository repository, IncidentAccessService incidentAccessService) {
        this.repository = repository;
        this.incidentAccessService = incidentAccessService;
    }

    // 사건 권한이 없는 계정이 응답 차이로 패키지 준비나 파기 상태를 알 수 없도록,
    // 사건 권한 확인과 업무폰 확인을 준비 전(409)과 파기(410) 확인보다 앞에 두었다.
    public OfflinePackageManifestServiceResponse manifestWithIncidentAccess(
            String incidentId, String policePhoneId, SuriMapAuthentication authentication) {
        incidentAccessService.requireIncidentAccess(parseIncidentId(incidentId), authentication);
        if (policePhoneId != null) {
            requireUuidPolicePhoneId(policePhoneId);
        }
        return manifest(incidentId, accountIdOf(authentication));
    }

    // 첫 버전의 행이 타일을 조회하기 전에 커밋되도록 트랜잭션으로 묶지 않는다.
    public OfflinePackageManifestServiceResponse manifest(String incidentId, UUID accountId) {
        return repository.manifest(incidentId, accountId);
    }

    @Transactional
    public void consumeSearchAreaChanged(EventPublishRequest event) {
        if (!"SEARCH_AREA_CHANGED".equals(event.getType())) {
            return;
        }
        Map<String, Object> payload = event.getPayload();
        // 관서 구역과 팀 구역의 변경, 도형이 그대로인 변경에서는 받을 타일이 달라지지 않는다.
        if (!"OVERALL".equals(payload.get("areaLevel"))
                || !payload.containsKey("overallAreaHash")) {
            return;
        }
        if (!payload.containsKey("id")
                || !payload.containsKey("incidentId")
                || !payload.containsKey("version")) {
            return;
        }

        String incidentId = String.valueOf(payload.get("incidentId"));
        String overallSearchAreaId = String.valueOf(payload.get("id"));
        long overallSearchAreaVersion = Long.parseLong(String.valueOf(payload.get("version")));
        String sourceHash = String.valueOf(payload.get("overallAreaHash"));
        repository.createNextManifestForOverallAreaChange(
                incidentId, overallSearchAreaId, overallSearchAreaVersion, sourceHash);
    }

    // 사건 ID는 UUID다. UUID가 아닌 값에는 사건 권한이 있을 수 없으므로 incident_access_denied로 거절된다.
    private static UUID parseIncidentId(String incidentId) {
        try {
            return UUID.fromString(incidentId);
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ErrorCode.INCIDENT_ACCESS_DENIED);
        }
    }

    // 업무폰 인증은 MDM 같은 인프라 계층이 맡는다(ADR-0037). 작업자는 다른 APP 쓰기 API와 같이 UUID 형식만 확인하게 했다.
    private static void requireUuidPolicePhoneId(String policePhoneId) {
        PolicePhoneIdFormat.parse(policePhoneId)
                .orElseThrow(() -> new BusinessException(ErrorCode.POLICE_PHONE_REQUIRED));
    }

    // 계정 ID가 UUID가 아니면 배정된 구역이 있을 수 없으므로, 배정 구역이 빈 manifest가 내려간다.
    private static UUID accountIdOf(SuriMapAuthentication authentication) {
        try {
            return UUID.fromString(authentication.getAccountId());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
