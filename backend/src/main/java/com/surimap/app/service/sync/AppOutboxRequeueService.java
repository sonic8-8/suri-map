package com.surimap.app.service.sync;

import com.surimap.app.service.sync.request.OutboxRequeueServiceRequest;
import com.surimap.app.service.sync.response.OutboxRequeueServiceResponse;
import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import com.surimap.incident.lifecycle.IncidentLifecycleQuery;
import com.surimap.incident.lifecycle.IncidentLifecycleSnapshot;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Service;

@Service
public class AppOutboxRequeueService {

    private static final long STALE_CLOCK_SYNC_AFTER_MS = 300_000L;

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

        boolean clockResyncRequired = requiresClockResync(request);
        return OutboxRequeueServiceResponse.builder()
                .operationId(request.getOperationId())
                .accepted(!clockResyncRequired)
                .serverTs(OffsetDateTime.now(clock).toString())
                .outboxStatus(clockResyncRequired ? "FAILED_RETRYABLE" : "PENDING")
                .retryable(true)
                .diagnosticState("RETRYABLE")
                .userSafeFailureCategory(
                        clockResyncRequired ? "CLOCK_RESYNC_REQUIRED" : "RETRYABLE_NETWORK")
                .build();
    }

    private boolean requiresClockResync(OutboxRequeueServiceRequest request) {
        if (request.getClockOffsetMs() == null
                || request.getClockSyncedAt() == null
                || Math.abs(request.getClockOffsetMs()) > AppSyncClockService.MAX_ALLOWED_SKEW_MS) {
            return true;
        }
        long clockSyncAgeMs =
                Duration.between(request.getClockSyncedAt(), request.getClientTs()).toMillis();
        return clockSyncAgeMs > STALE_CLOCK_SYNC_AFTER_MS;
    }
}
