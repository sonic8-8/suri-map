package com.surimap.app.controller.sync;

import com.surimap.app.controller.sync.response.OutboxRequeueErrorResponse;
import com.surimap.common.auth.guard.GuardException;
import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = OutboxRequeueController.class)
class OutboxRequeueExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<OutboxRequeueErrorResponse> handleBusinessException(BusinessException ex) {
        ErrorCode errorCode = ex.getErrorCode();
        var response = OutboxRequeueErrorResponse.builder().error(errorCode.getError());
        if (errorCode == ErrorCode.INCIDENT_CLOSED) {
            response.outboxStatus("FAILED_FINAL");
        } else {
            response.retryable(false);
        }
        return ResponseEntity.status(errorCode.getStatus()).body(response.build());
    }

    @ExceptionHandler(GuardException.class)
    ResponseEntity<OutboxRequeueErrorResponse> handleGuardException(GuardException ex) {
        return ResponseEntity.status(ex.getHttpStatus())
                .body(
                        OutboxRequeueErrorResponse.builder()
                                .error(ex.getErrorCode())
                                .retryable(false)
                                .build());
    }
}
