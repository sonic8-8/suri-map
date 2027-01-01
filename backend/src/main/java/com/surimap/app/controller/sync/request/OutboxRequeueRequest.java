package com.surimap.app.controller.sync.request;

import com.surimap.app.service.sync.request.OutboxRequeueServiceRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Builder
public class OutboxRequeueRequest {

    @NotBlank private String operationId;
    @NotNull private UUID incidentId;
    @NotBlank private String reason;
    @NotNull private OffsetDateTime clientTs;
    private Instant recordedAt;
    private Long clockOffsetMs;
    private OffsetDateTime clockSyncedAt;
    private Integer attemptCount;

    public OutboxRequeueServiceRequest toServiceRequest() {
        return OutboxRequeueServiceRequest.builder()
                .operationId(operationId)
                .incidentId(incidentId)
                .clientTs(clientTs)
                .recordedAt(recordedAt)
                .clockOffsetMs(clockOffsetMs)
                .clockSyncedAt(clockSyncedAt)
                .build();
    }
}
