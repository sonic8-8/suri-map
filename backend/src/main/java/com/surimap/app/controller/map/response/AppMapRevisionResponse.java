package com.surimap.app.controller.map.response;

import java.util.List;
import java.util.UUID;

// currentOpId는 사건의 현재 수색 차수다. opId와 다르면 업무폰에서 새 수색 차수로 전환된다.
public record AppMapRevisionResponse(
        UUID incidentId, UUID opId, UUID currentOpId, List<SourceRevision> sources) {

    public record SourceRevision(String source, String revision) {}
}
