package com.surimap.app.service.sync.request;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class OutboxRequeueServiceRequest {

    private final String operationId;
    private final UUID incidentId;
    private final OffsetDateTime clientTs;
    private final Instant recordedAt;
    private final Long clockOffsetMs;
    private final OffsetDateTime clockSyncedAt;
}
