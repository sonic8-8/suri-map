package com.surimap.app.controller.marker.request;

import com.surimap.app.service.marker.request.MarkerDeleteServiceRequest;
import com.surimap.global.auth.FieldWriteContext;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Instant;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class MarkerDeleteRequest {

    @NotNull @Positive private Long version;
    private String reason;
    private Instant clientTs;

    @Builder
    private MarkerDeleteRequest(Long version, String reason, Instant clientTs) {
        this.version = version;
        this.reason = reason;
        this.clientTs = clientTs;
    }

    public MarkerDeleteServiceRequest toServiceRequest(
            UUID markerId, FieldWriteContext authentication, String idempotencyKey) {
        return MarkerDeleteServiceRequest.builder()
                .markerId(markerId)
                .version(version)
                .reason(reason)
                .clientTs(clientTs)
                .authentication(authentication)
                .idempotencyKey(idempotencyKey)
                .build();
    }
}
