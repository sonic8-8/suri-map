package com.surimap.app.controller.sync;

import com.surimap.app.controller.sync.request.SyncClockRequest;
import com.surimap.app.controller.sync.response.SyncClockResponse;
import com.surimap.app.service.sync.AppSyncClockService;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.RequireChannel;
import com.surimap.common.auth.RequirePolicePhone;
import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SyncClockController {

    private final AppSyncClockService service;

    public SyncClockController(AppSyncClockService service) {
        this.service = service;
    }

    @PostMapping("/api/sync/clock")
    @RequireChannel(Channel.APP)
    @RequirePolicePhone
    public ResponseEntity<SyncClockResponse> syncClock(
            @RequestHeader(value = "X-PolicePhone-Id", required = false) String policePhoneId,
            @Valid @RequestBody SyncClockRequest request) {
        if (policePhoneId == null || policePhoneId.isBlank()) {
            throw new BusinessException(ErrorCode.POLICE_PHONE_REQUIRED);
        }
        return ResponseEntity.ok(SyncClockResponse.from(service.sync(request.toServiceRequest())));
    }
}
