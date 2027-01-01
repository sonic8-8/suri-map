package com.surimap.app.service.marker.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.surimap.global.auth.FieldWriteContext;
import com.surimap.global.geometry.GeoJsonPoint;
import java.time.Instant;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@JsonPropertyOrder({"version", "location", "memo", "type", "clientTs"})
public class MarkerUpdateServiceRequest {

    // URL의 마커 ID, 인증 정보, 요청 키는 JSON 본문 비교에서 제외한다.
    @JsonIgnore private UUID markerId;
    @JsonIgnore private FieldWriteContext authentication;
    @JsonIgnore private String idempotencyKey;
    private Long version;
    private GeoJsonPoint location;
    private String memo;
    private String type;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant clientTs;

    @Builder(toBuilder = true)
    private MarkerUpdateServiceRequest(
            UUID markerId,
            FieldWriteContext authentication,
            String idempotencyKey,
            Long version,
            GeoJsonPoint location,
            String memo,
            String type,
            Instant clientTs) {
        this.markerId = markerId;
        this.authentication = authentication;
        this.idempotencyKey = idempotencyKey;
        this.version = version;
        this.location = location;
        this.memo = memo;
        this.type = type;
        this.clientTs = clientTs;
    }
}
