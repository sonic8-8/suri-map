package com.surimap.api.controller.incident.request;

import jakarta.validation.constraints.NotBlank;

public record CloseIncidentRequest(
        @NotBlank String closeReason, Boolean confirmPersonalDataRemoval) {}
