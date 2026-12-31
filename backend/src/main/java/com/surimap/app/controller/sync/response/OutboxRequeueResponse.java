package com.surimap.app.controller.sync.response;

import com.surimap.app.service.sync.response.OutboxRequeueServiceResponse;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class OutboxRequeueResponse {

    private final String operationId;
    private final boolean accepted;
    private final String serverTs;
    private final String outboxStatus;
    private final boolean retryable;
    private final String diagnosticState;
    private final String userSafeFailureCategory;

    public static OutboxRequeueResponse from(OutboxRequeueServiceResponse response) {
        return OutboxRequeueResponse.builder()
                .operationId(response.getOperationId())
                .accepted(response.isAccepted())
                .serverTs(response.getServerTs())
                .outboxStatus(response.getOutboxStatus())
                .retryable(response.isRetryable())
                .diagnosticState(response.getDiagnosticState())
                .userSafeFailureCategory(response.getUserSafeFailureCategory())
                .build();
    }
}
