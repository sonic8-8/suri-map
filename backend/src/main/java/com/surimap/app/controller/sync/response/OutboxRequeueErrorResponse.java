package com.surimap.app.controller.sync.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class OutboxRequeueErrorResponse {

    private final String error;
    private final String outboxStatus;
    private final Boolean retryable;
}
