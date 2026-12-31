package com.surimap.app.controller.sync.request;

import com.surimap.app.service.sync.request.SyncClockServiceRequest;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Builder
public class SyncClockRequest {

    @NotBlank private String incidentId;
    @NotBlank private String clientTs;

    @AssertTrue
    public boolean isClientTsOffsetDateTime() {
        if (clientTs == null) {
            return false;
        }
        try {
            OffsetDateTime.parse(clientTs);
            return true;
        } catch (DateTimeParseException exception) {
            return false;
        }
    }

    public SyncClockServiceRequest toServiceRequest() {
        return SyncClockServiceRequest.builder().incidentId(incidentId).clientTs(clientTs).build();
    }
}
