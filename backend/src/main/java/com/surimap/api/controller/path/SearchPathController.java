package com.surimap.api.controller.path;

import com.surimap.api.controller.path.response.SearchPathQueryResponse;
import com.surimap.api.service.path.SearchPathService;
import com.surimap.api.service.path.request.SearchPathQueryServiceRequest;
import com.surimap.common.auth.SuriMapAuthentication;
import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import com.surimap.retention.purge.RecordLocationAccess;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SearchPathController {

    private final SearchPathService searchPathService;

    public SearchPathController(SearchPathService searchPathService) {
        this.searchPathService = searchPathService;
    }

    @GetMapping("/api/search-paths")
    @RecordLocationAccess(accessPurpose = "SEARCH_PATH_READ")
    public ResponseEntity<SearchPathQueryResponse> query(
            @RequestParam UUID incidentId,
            @RequestParam(required = false) UUID opId,
            @RequestParam(required = false) UUID accountId) {
        return ResponseEntity.ok(
                SearchPathQueryResponse.from(
                        searchPathService.queryWithIncidentAccess(
                                SearchPathQueryServiceRequest.builder()
                                        .incidentId(incidentId)
                                        .opId(opId)
                                        .accountId(accountId)
                                        .authentication(currentAuthentication())
                                        .build())));
    }

    private SuriMapAuthentication currentAuthentication() {
        if (SecurityContextHolder.getContext().getAuthentication()
                instanceof SuriMapAuthentication authentication) {
            return authentication;
        }
        throw new BusinessException(ErrorCode.CHANNEL_NOT_ALLOWED);
    }
}
