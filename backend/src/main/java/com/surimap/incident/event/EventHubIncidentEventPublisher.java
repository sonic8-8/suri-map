package com.surimap.incident.event;

import com.surimap.global.event.EventPublishRequest;
import com.surimap.global.event.EventPublisher;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** L1 incident event publish 요청을 S4 EventPublisher outbox로 넘기는 adapter. */
@Component
public class EventHubIncidentEventPublisher implements IncidentEventPublisher {

    private static final int PAYLOAD_FORMAT_VERSION = 1;
    private static final String INCIDENT_SOURCE_ENTITY_TYPE = "incident";
    private static final String ASSIGNMENT_SOURCE_ENTITY_TYPE = "incident_assignment";

    private final EventPublisher eventHub;

    public EventHubIncidentEventPublisher(EventPublisher eventHub) {
        this.eventHub = eventHub;
    }

    @Override
    public void publishIncidentCreated(IncidentCreatedEvent event) {
        Map<String, Object> payload = basePayload(event.id(), event.status(), event.version());
        payload.put("sourceIncidentId", event.sourceIncidentId());
        payload.put("memberAccountIds", event.memberAccountIds());
        publish(
                "INCIDENT_CREATED",
                event.id(),
                event.version(),
                INCIDENT_SOURCE_ENTITY_TYPE,
                payload);
    }

    @Override
    public void publishIncidentAssignmentChanged(IncidentAssignmentChangedEvent event) {
        Map<String, Object> payload = basePayload(event.id(), event.status(), event.version());
        payload.put("changedAccountIds", event.changedAccountIds());
        publish(
                "INCIDENT_ASSIGNMENT_CHANGED",
                event.id(),
                event.version(),
                ASSIGNMENT_SOURCE_ENTITY_TYPE,
                payload);
    }

    @Override
    public void publishIncidentClosed(IncidentClosedEvent event) {
        Map<String, Object> payload = basePayload(event.id(), event.status(), event.version());
        // SC-12 소비자는 JSONB/SSE 본문에서 closedAt을 읽으므로 전송 값을 명시 문자열로 고정한다.
        payload.put("closedAt", event.closedAt().toString());
        payload.put("writeDisabledReason", event.writeDisabledReason());
        publish(
                "INCIDENT_CLOSED",
                event.id(),
                event.version(),
                INCIDENT_SOURCE_ENTITY_TYPE,
                payload);
    }

    private void publish(
            String type,
            UUID incidentId,
            long version,
            String sourceEntityType,
            Map<String, Object> payload) {
        eventHub.publish(
                EventPublishRequest.builder()
                        .eventId(eventIdFor(type, incidentId, version))
                        .incidentId(incidentId)
                        .type(type)
                        .payloadFormatVersion(PAYLOAD_FORMAT_VERSION)
                        .sourceEntityType(sourceEntityType)
                        .sourceEntityId(incidentId)
                        .occurredAt(Instant.now())
                        .payload(payload)
                        .build());
    }

    private static Map<String, Object> basePayload(UUID id, String status, long version) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", id.toString());
        payload.put("status", status);
        payload.put("version", version);
        return payload;
    }

    private static UUID eventIdFor(String type, UUID incidentId, long version) {
        String seed = "event:" + type + ":" + incidentId + ":v" + version;
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }
}
