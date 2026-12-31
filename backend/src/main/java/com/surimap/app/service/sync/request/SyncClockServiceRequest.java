package com.surimap.app.service.sync.request;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class SyncClockServiceRequest {

    private final String incidentId;
    private final String clientTs;
}
