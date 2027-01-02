package com.surimap.app.service.sync;

import com.surimap.app.service.sync.request.OutboxRequeueServiceRequest;
import com.surimap.app.service.sync.response.OutboxRequeueServiceResponse;
import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import com.surimap.incident.lifecycle.IncidentLifecycleQuery;
import com.surimap.incident.lifecycle.IncidentLifecycleSnapshot;
import java.time.Clock;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Service;

@Service
public class AppOutboxRequeueService {

    private final IncidentLifecycleQuery incidentLifecycleQuery;
    private final Clock clock;

    public AppOutboxRequeueService(IncidentLifecycleQuery incidentLifecycleQuery, Clock clock) {
        this.incidentLifecycleQuery = incidentLifecycleQuery;
        this.clock = clock;
    }

    public OutboxRequeueServiceResponse diagnose(OutboxRequeueServiceRequest request) {
        if (incidentLifecycleQuery
                .findByIncidentId(request.getIncidentId())
                .filter(IncidentLifecycleSnapshot::isClosed)
                .filter(closed -> !closed.closedAtOrAfter(request.getRecordedAt()))
                .isPresent()) {
            throw new BusinessException(ErrorCode.INCIDENT_CLOSED);
        }

        return OutboxRequeueServiceResponse.builder()
                .operationId(request.getOperationId())
                .accepted(true)
                .serverTs(OffsetDateTime.now(clock).toString())
                .outboxStatus("PENDING")
                .retryable(true)
                .diagnosticState("RETRYABLE")
                .userSafeFailureCategory("RETRYABLE_NETWORK")
                .build();
    }
}
