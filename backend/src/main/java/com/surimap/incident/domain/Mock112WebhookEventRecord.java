package com.surimap.incident.domain;

import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** mock-112 webhook idempotency row. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Mock112WebhookEventRecord {

    private static final String RESERVED = "RESERVED";
    private static final String COMPLETED = "COMPLETED";

    private String eventId;
    private String eventType;
    private UUID sourceIncidentId;
    private String requestBodyHash;
    private String webhookStatus;
    private UUID incidentId;
    private String incidentStatus;
    private Long incidentVersion;
    private String responseBodyJson;

    /** 이벤트를 처리하기 전에 이벤트 ID를 예약한다. */
    public static Mock112WebhookEventRecord reserve(
            String eventId, String eventType, UUID sourceIncidentId, String requestBodyHash) {
        Mock112WebhookEventRecord record = new Mock112WebhookEventRecord();
        record.eventId = eventId;
        record.eventType = eventType;
        record.sourceIncidentId = sourceIncidentId;
        record.requestBodyHash = requestBodyHash;
        record.webhookStatus = RESERVED;
        return record;
    }

    public void complete(
            UUID incidentId, String incidentStatus, long incidentVersion, String responseBodyJson) {
        this.webhookStatus = COMPLETED;
        this.incidentId = incidentId;
        this.incidentStatus = incidentStatus;
        this.incidentVersion = incidentVersion;
        this.responseBodyJson = responseBodyJson;
    }

    public boolean isCompleted() {
        return COMPLETED.equals(webhookStatus);
    }
}
