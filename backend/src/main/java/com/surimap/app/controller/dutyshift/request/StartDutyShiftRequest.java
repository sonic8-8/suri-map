package com.surimap.app.controller.dutyshift.request;

import com.surimap.global.auth.IncidentTargetRequest;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.UUID;

public record StartDutyShiftRequest(
        @NotNull UUID incidentId, @NotNull UUID opId, @NotNull OffsetDateTime clientTs)
        implements IncidentTargetRequest {}
