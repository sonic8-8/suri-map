package com.surimap.incident.domain;

import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** missing_person 테이블 row. {@code importedAt}은 import 추적용 내부 값이라 소비자 DTO에는 노출하지 않는다. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MissingPersonRecord {

    private UUID incidentId;
    private String displayName;
    private String photoObjectKey;
    private String appearanceText;
    private String lastSeenLocationText;
    private Instant lastSeenAt;
    private Instant importedAt;

    @Builder
    private MissingPersonRecord(
            UUID incidentId,
            String displayName,
            String photoObjectKey,
            String appearanceText,
            String lastSeenLocationText,
            Instant lastSeenAt,
            Instant importedAt) {
        this.incidentId = incidentId;
        this.displayName = displayName;
        this.photoObjectKey = photoObjectKey;
        this.appearanceText = appearanceText;
        this.lastSeenLocationText = lastSeenLocationText;
        this.lastSeenAt = lastSeenAt;
        this.importedAt = importedAt;
    }
}
