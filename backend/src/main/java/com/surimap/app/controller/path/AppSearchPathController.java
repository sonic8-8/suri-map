package com.surimap.app.controller.path;

import com.surimap.app.controller.path.request.SearchPathPointsAppendRequest;
import com.surimap.app.controller.path.request.SearchPathStartRequest;
import com.surimap.app.controller.path.request.SearchPathStatusUpdateRequest;
import com.surimap.app.controller.path.response.SearchPathPointsAppendResponse;
import com.surimap.app.controller.path.response.SearchPathStartResponse;
import com.surimap.app.controller.path.response.SearchPathStatusUpdateResponse;
import com.surimap.app.service.path.AppSearchPathService;
import com.surimap.app.service.path.response.SearchPathStartServiceResponse;
import com.surimap.app.service.path.response.SearchPathStatusUpdateServiceResponse;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.RequireChannel;
import com.surimap.common.auth.SuriMapAuthentication;
import com.surimap.domain.path.exception.SearchPathGuardException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/search-paths")
public class AppSearchPathController {

    private final AppSearchPathService appSearchPathService;

    public AppSearchPathController(AppSearchPathService appSearchPathService) {
        this.appSearchPathService = appSearchPathService;
    }

    @PostMapping
    @RequireChannel(Channel.APP)
    public ResponseEntity<SearchPathStartResponse> start(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody SearchPathStartRequest request) {
        requireIdempotencyKey(idempotencyKey);
        UUID accountId = currentAppAccountId();
        SearchPathStartServiceResponse response =
                appSearchPathService.start(request.toServiceRequest(accountId, idempotencyKey));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(SearchPathStartResponse.from(response));
    }

    @PatchMapping("/{searchPathId}")
    @RequireChannel(Channel.APP)
    public ResponseEntity<SearchPathStatusUpdateResponse> updateStatus(
            @PathVariable UUID searchPathId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody SearchPathStatusUpdateRequest request) {
        requireIdempotencyKey(idempotencyKey);
        UUID accountId = currentAppAccountId();
        SearchPathStatusUpdateServiceResponse response =
                appSearchPathService.updateStatus(
                        request.toServiceRequest(searchPathId, accountId, idempotencyKey));
        return ResponseEntity.ok(SearchPathStatusUpdateResponse.from(response));
    }

    @PostMapping("/batch")
    @RequireChannel(Channel.APP)
    public ResponseEntity<SearchPathPointsAppendResponse> appendPoints(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody SearchPathPointsAppendRequest request) {
        requireIdempotencyKey(idempotencyKey);
        return ResponseEntity.ok(
                SearchPathPointsAppendResponse.from(
                        appSearchPathService.appendPoints(
                                request.toServiceRequest(currentAppAccountId(), idempotencyKey))));
    }

    private void requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new SearchPathGuardException("write_conflict");
        }
    }

    private UUID currentAppAccountId() {
        var current = SecurityContextHolder.getContext().getAuthentication();
        if (current instanceof SuriMapAuthentication authentication) {
            if (authentication.getChannel() == Channel.WEB) {
                throw new SearchPathGuardException("channel_not_allowed");
            }
            return UUID.fromString(authentication.getAccountId());
        }
        throw new SearchPathGuardException("channel_not_allowed");
    }
}
