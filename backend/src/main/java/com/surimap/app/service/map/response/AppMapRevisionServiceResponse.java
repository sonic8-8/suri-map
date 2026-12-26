package com.surimap.app.service.map.response;

import java.util.List;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AppMapRevisionServiceResponse {

    private UUID incidentId;
    private UUID opId;
    private UUID currentOpId;
    private List<SourceRevision> sources;

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class SourceRevision {

        private String source;
        private String revision;
    }
}
