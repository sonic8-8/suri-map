package com.surimap.incident.domain;

import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * incident 테이블 row의 도메인 표현. mock-112 {@code sourceIncidentId}·내부 UUID·상태·버전을 보관하며 MyBatis mapper가
 * 읽고 쓴다.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IncidentRecord {

    private static final long INITIAL_VERSION = 1L;

    private UUID id;
    private UUID sourceIncidentId;
    private String title;
    private String status;
    private Instant openedAt;
    private Instant closedAt;
    private UUID closedByAccountId;
    private long version;

    @Builder
    private IncidentRecord(
            UUID id,
            UUID sourceIncidentId,
            String title,
            String status,
            Instant openedAt,
            Instant closedAt,
            UUID closedByAccountId,
            long version) {
        this.id = id;
        this.sourceIncidentId = sourceIncidentId;
        this.title = title;
        this.status = status;
        this.openedAt = openedAt;
        this.closedAt = closedAt;
        this.closedByAccountId = closedByAccountId;
        this.version = version;
    }

    /** 112에서 가져온 사건을 진행 중 상태로 만든다. */
    public static IncidentRecord open(
            UUID id, UUID sourceIncidentId, String title, Instant openedAt) {
        return builder()
                .id(id)
                .sourceIncidentId(sourceIncidentId)
                .title(title)
                .status(IncidentStatus.OPEN.name())
                .openedAt(openedAt)
                .version(INITIAL_VERSION)
                .build();
    }
}
