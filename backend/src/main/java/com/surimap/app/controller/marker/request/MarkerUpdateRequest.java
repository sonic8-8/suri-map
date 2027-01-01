package com.surimap.app.controller.marker.request;

import com.surimap.app.service.marker.request.MarkerUpdateServiceRequest;
import com.surimap.global.auth.FieldWriteContext;
import com.surimap.global.geometry.GeoJsonPoint;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Instant;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class MarkerUpdateRequest {

    @NotNull @Positive private Long version;
    private GeoJsonPoint location;
    private String memo;
    private String type;
    private Instant clientTs;

    @Builder
    private MarkerUpdateRequest(
            Long version, GeoJsonPoint location, String memo, String type, Instant clientTs) {
        this.version = version;
        this.location = location;
        this.memo = memo;
        this.type = type;
        this.clientTs = clientTs;
    }

    public MarkerUpdateServiceRequest toServiceRequest(
            UUID markerId, FieldWriteContext authentication, String idempotencyKey) {
        return MarkerUpdateServiceRequest.builder()
                .markerId(markerId)
                .version(version)
                .location(location)
                .memo(memo)
                .type(type)
                .clientTs(clientTs)
                .authentication(authentication)
                .idempotencyKey(idempotencyKey)
                .build();
    }
}
