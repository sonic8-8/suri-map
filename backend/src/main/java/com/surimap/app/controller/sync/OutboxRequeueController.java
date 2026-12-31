package com.surimap.app.controller.sync;

import com.surimap.app.controller.sync.request.OutboxRequeueRequest;
import com.surimap.app.controller.sync.response.OutboxRequeueResponse;
import com.surimap.app.service.sync.AppOutboxRequeueService;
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
public class OutboxRequeueController {

    private final AppOutboxRequeueService service;

    public OutboxRequeueController(AppOutboxRequeueService service) {
        this.service = service;
    }

    @PostMapping("/api/sync/outbox/requeue")
    @RequireChannel(Channel.APP)
    @RequirePolicePhone
    public ResponseEntity<OutboxRequeueResponse> requeue(
            @RequestHeader(value = "X-PolicePhone-Id", required = false) String policePhoneId,
            @Valid @RequestBody OutboxRequeueRequest request) {
        if (policePhoneId == null || policePhoneId.isBlank()) {
            throw new BusinessException(ErrorCode.POLICE_PHONE_REQUIRED);
        }
        return ResponseEntity.accepted()
                .body(OutboxRequeueResponse.from(service.diagnose(request.toServiceRequest())));
    }
}
