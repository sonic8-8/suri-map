package com.surimap.global.event;

import com.surimap.domain.path.SearchPath;
import com.surimap.domain.path.SearchPathApiException;
import com.surimap.domain.path.SearchPathEventType;
import com.surimap.domain.path.exception.SearchPathGuardException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class SearchPathEventPublisher {

    private static final int PAYLOAD_FORMAT_VERSION = 1;
    private static final String PATH_APPENDED = "PATH_APPENDED";

    private final EventPublisher eventHub;

    public SearchPathEventPublisher(EventPublisher eventHub) {
        this.eventHub = eventHub;
    }

    public void publishLifecycle(SearchPath path, SearchPathEventType eventType) {
        validateLifecycle(path, eventType);
        publishPathEvent(eventType.name(), path);
    }

    public void publishPathAppended(SearchPath path) {
        validatePath(path);
        publishPathEvent(PATH_APPENDED, path);
    }

    private void publishPathEvent(String eventType, SearchPath path) {
        Instant occurredAt = Instant.now();
        eventHub.publish(
                EventPublishRequest.builder()
                        .eventId(eventIdFor(eventType, path.getId(), path.getVersion()))
                        .incidentId(path.getIncidentId())
                        .type(eventType)
                        .payloadFormatVersion(PAYLOAD_FORMAT_VERSION)
                        .sourceEntityType("search_path")
                        .sourceEntityId(path.getId())
                        .occurredAt(occurredAt)
                        .payload(basePayload(path, occurredAt))
                        .build());
    }

    private static void validateLifecycle(SearchPath path, SearchPathEventType eventType) {
        if (eventType == null
                || path == null
                || path.getId() == null
                || path.getIncidentId() == null
                || path.getOpId() == null) {
            throw new SearchPathGuardException("write_conflict");
        }
        if (path.getAccountId() == null || path.getStatus() == null || path.getVersion() <= 0) {
            throw new SearchPathGuardException("write_conflict");
        }
    }

    private static void validatePath(SearchPath path) {
        if (invalidPath(path)) {
            throw new SearchPathApiException("write_conflict");
        }
    }

    private static boolean invalidPath(SearchPath path) {
        return path == null
                || path.getId() == null
                || path.getIncidentId() == null
                || path.getStatus() == null
                || path.getVersion() <= 0
                || path.getOpId() == null
                || path.getAccountId() == null;
    }

    private static UUID eventIdFor(String type, UUID sourceId, long version) {
        String seed = "event:%s:%s:v%d".formatted(type, sourceId, version);
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    private static Map<String, Object> basePayload(SearchPath path, Instant occurredAt) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", path.getId().toString());
        payload.put("incidentId", path.getIncidentId().toString());
        payload.put("opId", path.getOpId().toString());
        payload.put("accountId", path.getAccountId().toString());
        payload.put("status", path.getStatus().name());
        payload.put("version", path.getVersion());
        payload.put("sequence", path.getVersion());
        payload.put("serverTs", occurredAt.toString());
        return payload;
    }
}
