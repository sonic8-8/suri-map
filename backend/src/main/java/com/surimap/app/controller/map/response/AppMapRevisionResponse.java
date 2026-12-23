package com.surimap.app.controller.map.response;

import com.surimap.app.service.map.response.AppMapRevisionServiceResponse;
import java.util.List;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

// currentOpId는 사건의 현재 수색 차수다. opId와 다르면 업무폰에서 새 수색 차수로 전환된다.
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AppMapRevisionResponse {

    private UUID incidentId;
    private UUID opId;
    private UUID currentOpId;
    private List<SourceRevision> sources;

    public static AppMapRevisionResponse from(AppMapRevisionServiceResponse response) {
        return AppMapRevisionResponse.builder()
                .incidentId(response.getIncidentId())
                .opId(response.getOpId())
                .currentOpId(response.getCurrentOpId())
                .sources(response.getSources().stream().map(SourceRevision::from).toList())
                .build();
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class SourceRevision {

        private String source;
        private String revision;

        private static SourceRevision from(AppMapRevisionServiceResponse.SourceRevision source) {
            return SourceRevision.builder()
                    .source(source.getSource())
                    .revision(source.getRevision())
                    .build();
        }
    }
}
