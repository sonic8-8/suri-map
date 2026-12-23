package com.surimap.domain.marker;

import java.time.Instant;
import java.util.UUID;

public interface MarkerPublishPayload {

    UUID getId();

    UUID getIncidentId();

    UUID getOpId();

    String getStatus();

    long getVersion();

    String getType();

    Instant getClientTs();
}
