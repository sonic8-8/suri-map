package com.surimap.api.service.path.request;

import com.surimap.global.auth.SuriMapPrincipal;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class SearchPathQueryServiceRequest {

    private UUID incidentId;
    private UUID opId;
    private UUID accountId;
    private SuriMapPrincipal authentication;

    @Builder
    private SearchPathQueryServiceRequest(
            UUID incidentId, UUID opId, UUID accountId, SuriMapPrincipal authentication) {
        this.incidentId = incidentId;
        this.opId = opId;
        this.accountId = accountId;
        this.authentication = authentication;
    }
}
