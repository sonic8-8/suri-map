package com.surimap.incident.lifecycle;

import com.surimap.incident.domain.IncidentStatus;
import java.time.Instant;
import java.util.UUID;

/** write guard가 비교하는 incident lifecycle 최소 상태. */
public record IncidentLifecycleSnapshot(
        UUID incidentId, String status, long version, Instant closedAt) {

    public boolean isOpen() {
        return IncidentStatus.OPEN.name().equals(status);
    }

    public boolean isClosed() {
        return IncidentStatus.CLOSED.name().equals(status);
    }

    public boolean closedAtOrAfter(Instant recordedAt) {
        return isClosed()
                && closedAt != null
                && recordedAt != null
                && !recordedAt.isAfter(closedAt);
    }
}
