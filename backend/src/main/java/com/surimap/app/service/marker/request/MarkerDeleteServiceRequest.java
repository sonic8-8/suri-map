package com.surimap.app.service.marker.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.surimap.global.auth.FieldWriteContext;
import java.time.Instant;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@JsonPropertyOrder({"version", "reason", "clientTs"})
public class MarkerDeleteServiceRequest {

    // URL의 마커 ID, 인증 정보, 요청 키는 JSON 본문 비교에서 제외한다.
    @JsonIgnore private UUID markerId;
    @JsonIgnore private FieldWriteContext authentication;
    @JsonIgnore private String idempotencyKey;
    private Long version;
    private String reason;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant clientTs;

    @Builder(toBuilder = true)
    private MarkerDeleteServiceRequest(
            UUID markerId,
            FieldWriteContext authentication,
            String idempotencyKey,
            Long version,
            String reason,
            Instant clientTs) {
        this.markerId = markerId;
        this.authentication = authentication;
        this.idempotencyKey = idempotencyKey;
        this.version = version;
        this.reason = reason;
        this.clientTs = clientTs;
    }
}
