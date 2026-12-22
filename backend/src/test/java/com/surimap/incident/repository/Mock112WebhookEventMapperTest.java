package com.surimap.incident.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.surimap.incident.domain.IncidentRecord;
import com.surimap.incident.domain.Mock112WebhookEventRecord;
import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class Mock112WebhookEventMapperTest extends PostGisIntegrationTestSupport {

    private static final Instant NOW = Instant.parse("2026-09-26T00:00:00Z");

    @Autowired private Mock112WebhookEventMapper mapper;
    @Autowired private IncidentMapper incidentMapper;

    @Test
    @DisplayName("예약한 웹훅 이벤트를 완료하면 처리한 사건과 응답이 저장된다")
    void complete_reserved_event_stores_processed_incident_and_response() {
        // given: 사건이 있고, 처리 전에 웹훅 이벤트를 예약해 저장했다.
        UUID incidentId = UUID.randomUUID();
        UUID sourceIncidentId = UUID.randomUUID();
        incidentMapper.insertIncident(
                IncidentRecord.open(incidentId, sourceIncidentId, "무등산 실종 신고", NOW), NOW);
        Mock112WebhookEventRecord event =
                Mock112WebhookEventRecord.reserve(
                        "event-1", "INCIDENT_READY", sourceIncidentId, "a".repeat(64));
        mapper.insertReserved(event, NOW);
        assertThat(mapper.findByEventId("event-1").orElseThrow().isCompleted()).isFalse();

        // when: 처리 결과로 완료한다.
        event.complete(incidentId, "OPEN", 1L, "{}");
        mapper.complete(event, NOW);

        // then: 요청 내용은 그대로 두고 처리 결과가 저장된다.
        Mock112WebhookEventRecord completed = mapper.findByEventId("event-1").orElseThrow();
        assertThat(completed.isCompleted()).isTrue();
        assertThat(completed.getEventType()).isEqualTo("INCIDENT_READY");
        assertThat(completed.getSourceIncidentId()).isEqualTo(sourceIncidentId);
        assertThat(completed.getRequestBodyHash()).isEqualTo("a".repeat(64));
        assertThat(completed.getIncidentId()).isEqualTo(incidentId);
        assertThat(completed.getIncidentStatus()).isEqualTo("OPEN");
        assertThat(completed.getIncidentVersion()).isEqualTo(1L);
        assertThat(completed.getResponseBodyJson()).isEqualTo("{}");
    }
}
