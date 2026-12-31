package com.surimap.app.service.sync.response;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class OutboxRequeueServiceResponse {

    private final String operationId;
    private final boolean accepted;
    private final String serverTs;
    private final String outboxStatus;
    private final boolean retryable;
    private final String diagnosticState;
    private final String userSafeFailureCategory;
}
