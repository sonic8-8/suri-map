package com.surimap.sync.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class IdempotencyRecordMapperTest extends PostGisIntegrationTestSupport {

    private static final Instant RESERVED_AT = Instant.parse("2026-09-26T00:00:00Z");
    private static final Instant COMPLETED_AT = Instant.parse("2026-09-26T00:00:01Z");

    @Autowired private IdempotencyRecordMapper mapper;

    @Test
    @DisplayName("예약한 멱등 기록을 사건 결과로 완료하면 요청 내용은 그대로이고 사건 ID와 상태, 버전, 응답이 저장된다")
    void complete_reserved_record_with_incident_keeps_request_and_stores_result() {
        // given
        UUID recordId = UUID.randomUUID();
        UUID incidentId = UUID.randomUUID();
        String requestBodyHash = "a".repeat(64);
        IdempotencyRecord record =
                IdempotencyRecord.reserveWithoutRequesterAccount(
                        recordId,
                        "idem-1",
                        requestBodyHash,
                        "/api/incidents/import",
                        "POST",
                        RESERVED_AT);
        assertThat(mapper.insert(record)).isEqualTo(1);
        assertThat(findRecord().isCompleted()).isFalse();

        // when
        record.completeWithIncident(incidentId, "OPEN", 7L, 201, "{}", COMPLETED_AT);
        mapper.updateByIdempotencyKeyAndEndpoint(record);

        // then
        IdempotencyRecord completed = findRecord();
        assertThat(completed.isCompleted()).isTrue();
        assertThat(completed.getId()).isEqualTo(recordId);
        assertThat(completed.getRequestBodyHash()).isEqualTo(requestBodyHash);
        assertThat(completed.getIncidentId()).isEqualTo(incidentId);
        assertThat(completed.getResultEntityType()).isEqualTo("incident");
        assertThat(completed.getResultEntityId()).isEqualTo(incidentId);
        assertThat(completed.getResultEntityStatus()).isEqualTo("OPEN");
        assertThat(completed.getResultEntityVersion()).isEqualTo(7L);
        assertThat(completed.getResponseStatusCode()).isEqualTo(201);
        assertThat(completed.getResponseBodyJson()).isEqualTo("{}");
        assertThat(completed).usingRecursiveComparison().isEqualTo(record);
    }

    private IdempotencyRecord findRecord() {
        return mapper.findByIdempotencyKeyAndEndpoint("idem-1", "/api/incidents/import", "POST")
                .orElseThrow();
    }
}
