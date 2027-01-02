package com.surimap.app.controller.path.request;

import com.surimap.app.service.path.request.SearchPathPointsAppendServiceRequest;
import java.util.List;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class SearchPathPointsAppendRequest {

    private UUID incidentId;
    private UUID opId;
    private UUID pathId;
    private List<SearchPathPointRequest> points;

    @Builder
    private SearchPathPointsAppendRequest(
            UUID incidentId, UUID opId, UUID pathId, List<SearchPathPointRequest> points) {
        this.incidentId = incidentId;
        this.opId = opId;
        this.pathId = pathId;
        this.points = points;
    }

    public SearchPathPointsAppendServiceRequest toServiceRequest(
            UUID accountId, String idempotencyKey) {
        return SearchPathPointsAppendServiceRequest.builder()
                .incidentId(incidentId)
                .opId(opId)
                .pathId(pathId)
                .points(
                        points == null
                                ? null
                                : points.stream()
                                        .map(SearchPathPointRequest::toServiceRequest)
                                        .toList())
                .accountId(accountId)
                .idempotencyKey(idempotencyKey)
                .build();
    }
}
