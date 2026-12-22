package com.surimap.incident.domain;

import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * idempotency_record 테이블 row 표현. {@code POST /api/incidents/import}의 중복 호출을 같은 응답으로 replay하기 위한
 * idempotency key·request body hash·결과 entity 식별자·status·version을 보관한다.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IncidentImportIdempotencyRecord {

    private static final String RESERVED = "RESERVED";
    private static final String COMPLETED = "COMPLETED";

    private UUID id;
    private String idempotencyKey;
    private String requestBodyHash;
    private String requestPath;
    private String requestMethod;
    private String idempotencyStatus;
    private UUID resultEntityId;
    private String resultEntityStatus;
    private Long resultEntityVersion;

    /** 요청을 처리하기 전에 멱등 키를 예약한다. */
    public static IncidentImportIdempotencyRecord reserve(
            UUID id,
            String idempotencyKey,
            String requestBodyHash,
            String requestPath,
            String requestMethod) {
        IncidentImportIdempotencyRecord record = new IncidentImportIdempotencyRecord();
        record.id = id;
        record.idempotencyKey = idempotencyKey;
        record.requestBodyHash = requestBodyHash;
        record.requestPath = requestPath;
        record.requestMethod = requestMethod;
        record.idempotencyStatus = RESERVED;
        return record;
    }

    public void complete(UUID incidentId, String incidentStatus, long incidentVersion) {
        idempotencyStatus = COMPLETED;
        resultEntityId = incidentId;
        resultEntityStatus = incidentStatus;
        resultEntityVersion = incidentVersion;
    }

    public boolean isCompleted() {
        return COMPLETED.equals(idempotencyStatus);
    }
}
