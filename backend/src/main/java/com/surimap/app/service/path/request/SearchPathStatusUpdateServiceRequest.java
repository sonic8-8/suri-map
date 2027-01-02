package com.surimap.app.service.path.request;

import java.time.Instant;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class SearchPathStatusUpdateServiceRequest {

    private UUID searchPathId;
    private UUID accountId;
    private SearchPathLifecycleAction action;
    private Instant clientTs;
    private String idempotencyKey;

    @Builder(toBuilder = true)
    private SearchPathStatusUpdateServiceRequest(
            UUID searchPathId,
            UUID accountId,
            SearchPathLifecycleAction action,
            Instant clientTs,
            String idempotencyKey) {
        this.searchPathId = searchPathId;
        this.accountId = accountId;
        this.action = action;
        this.clientTs = clientTs;
        this.idempotencyKey = idempotencyKey;
    }
}
