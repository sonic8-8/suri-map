package com.surimap.app.service.sync.response;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class SyncClockServiceResponse {

    private final String clientTs;
    private final String serverTs;
    private final long clockOffsetMs;
    private final String clockSyncedAt;
    private final long maxAllowedSkewMs;
}
