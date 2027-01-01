package com.surimap.api.controller.operationalperiod.request;

import com.surimap.global.auth.IncidentTargetRequest;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.UUID;

public record CreateOperationalPeriodRequest(
        @NotNull UUID incidentId,
        @NotNull String reason,
        String reasonMemo,
        String handoverMemo,
        @NotNull OffsetDateTime clientTs)
        implements IncidentTargetRequest {}
