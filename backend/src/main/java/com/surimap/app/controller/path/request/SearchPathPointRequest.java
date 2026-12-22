package com.surimap.app.controller.path.request;

import com.surimap.app.service.path.request.SearchPathPointServiceRequest;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class SearchPathPointRequest {

    private String pointId;
    private BigDecimal lon;
    private BigDecimal lat;
    private BigDecimal speedMps;
    private Integer horizontalAccuracyM;
    private OffsetDateTime clientTs;
    private String locationProvider;
    private Long elapsedRealtimeNanos;

    @Builder
    private SearchPathPointRequest(
            String pointId,
            BigDecimal lon,
            BigDecimal lat,
            BigDecimal speedMps,
            Integer horizontalAccuracyM,
            OffsetDateTime clientTs,
            String locationProvider,
            Long elapsedRealtimeNanos) {
        this.pointId = pointId;
        this.lon = lon;
        this.lat = lat;
        this.speedMps = speedMps;
        this.horizontalAccuracyM = horizontalAccuracyM;
        this.clientTs = clientTs;
        this.locationProvider = locationProvider;
        this.elapsedRealtimeNanos = elapsedRealtimeNanos;
    }

    SearchPathPointServiceRequest toServiceRequest() {
        return SearchPathPointServiceRequest.builder()
                .pointId(pointId)
                .lon(lon)
                .lat(lat)
                .speedMps(speedMps)
                .horizontalAccuracyM(horizontalAccuracyM)
                .clientTs(clientTs)
                .locationProvider(locationProvider)
                .elapsedRealtimeNanos(elapsedRealtimeNanos)
                .build();
    }
}
