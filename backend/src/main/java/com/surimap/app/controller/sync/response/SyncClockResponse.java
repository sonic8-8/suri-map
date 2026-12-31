package com.surimap.app.controller.sync.response;

import com.surimap.app.service.sync.response.SyncClockServiceResponse;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class SyncClockResponse {

    private final String clientTs;
    private final String serverTs;
    private final long clockOffsetMs;
    private final String clockSyncedAt;
    private final long maxAllowedSkewMs;

    public static SyncClockResponse from(SyncClockServiceResponse response) {
        return SyncClockResponse.builder()
                .clientTs(response.getClientTs())
                .serverTs(response.getServerTs())
                .clockOffsetMs(response.getClockOffsetMs())
                .clockSyncedAt(response.getClockSyncedAt())
                .maxAllowedSkewMs(response.getMaxAllowedSkewMs())
                .build();
    }
}
