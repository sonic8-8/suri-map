package com.surimap.incident.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.surimap.incident.domain.IncidentImportIdempotencyRecord;
import com.surimap.incident.domain.IncidentRecord;
import com.surimap.incident.domain.MissingPersonRecord;
import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class IncidentMapperTest extends PostGisIntegrationTestSupport {

    private static final Instant NOW = Instant.parse("2026-09-26T00:00:00Z");

    @Autowired private IncidentMapper mapper;

    @Test
    @DisplayName("SSE 순번은 사건별로 증가하며 업무 버전을 바꾸지 않는다")
    void increment_sse_sequence_preserves_business_version_and_other_incidents() {
        // given: 업무 버전이 7인 사건 두 개가 있고, 아직 SSE 순번을 배정하지 않았다.
        UUID incidentId = insertIncident();
        UUID otherIncidentId = insertIncident();
        assertThat(mapper.findLastSseSequence(incidentId)).isZero();

        // when: 한 사건의 SSE 순번을 두 번 증가시킨다.
        assertThat(mapper.incrementAndGetSseSequence(incidentId)).isEqualTo(1L);
        assertThat(mapper.incrementAndGetSseSequence(incidentId)).isEqualTo(2L);

        // then: 해당 사건의 순번만 저장되고 업무 버전과 다른 사건은 그대로다.
        assertThat(mapper.findLastSseSequence(incidentId)).isEqualTo(2L);
        assertThat(mapper.findLastSseSequence(otherIncidentId)).isZero();
        assertThat(mapper.findByIncidentId(incidentId).orElseThrow().getVersion()).isEqualTo(7L);
    }

    @Test
    @DisplayName("가져온 사건과 실종자를 저장하면 같은 값으로 조회된다")
    void insert_incident_and_missing_person_then_find_returns_same_values() {
        // given: 112에서 가져온 사건과 실종자가 있다.
        UUID incidentId = UUID.randomUUID();
        UUID sourceIncidentId = UUID.randomUUID();
        Instant openedAt = Instant.parse("2026-09-25T23:30:00Z");
        Instant lastSeenAt = Instant.parse("2026-09-25T22:00:00Z");

        // when: 사건과 실종자를 저장한다.
        mapper.insertIncident(
                IncidentRecord.open(incidentId, sourceIncidentId, "무등산 실종 신고", openedAt), NOW);
        mapper.insertMissingPerson(
                MissingPersonRecord.builder()
                        .incidentId(incidentId)
                        .displayName("가상 실종자")
                        .photoObjectKey("photo/001.jpg")
                        .appearanceText("남색 점퍼")
                        .lastSeenLocationText("무등산 입구")
                        .lastSeenAt(lastSeenAt)
                        .importedAt(NOW)
                        .build());

        // then: 진행 중이고 버전이 1인 사건과 실종자가 그대로 조회된다.
        IncidentRecord incident = mapper.findBySourceIncidentId(sourceIncidentId).orElseThrow();
        assertThat(incident.getId()).isEqualTo(incidentId);
        assertThat(incident.getSourceIncidentId()).isEqualTo(sourceIncidentId);
        assertThat(incident.getTitle()).isEqualTo("무등산 실종 신고");
        assertThat(incident.getStatus()).isEqualTo("OPEN");
        assertThat(incident.getOpenedAt()).isEqualTo(openedAt);
        assertThat(incident.getClosedAt()).isNull();
        assertThat(incident.getClosedByAccountId()).isNull();
        assertThat(incident.getVersion()).isEqualTo(1L);
        MissingPersonRecord missingPerson =
                mapper.findMissingPersonByIncidentId(incidentId).orElseThrow();
        assertThat(missingPerson.getIncidentId()).isEqualTo(incidentId);
        assertThat(missingPerson.getDisplayName()).isEqualTo("가상 실종자");
        assertThat(missingPerson.getPhotoObjectKey()).isEqualTo("photo/001.jpg");
        assertThat(missingPerson.getAppearanceText()).isEqualTo("남색 점퍼");
        assertThat(missingPerson.getLastSeenLocationText()).isEqualTo("무등산 입구");
        assertThat(missingPerson.getLastSeenAt()).isEqualTo(lastSeenAt);
        assertThat(missingPerson.getImportedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("예약한 멱등 기록을 완료하면 결과 사건의 상태와 버전이 저장된다")
    void complete_reserved_idempotency_record_stores_result_incident() {
        // given: 처리 전에 멱등 키를 예약해 저장했다.
        UUID incidentId = insertIncident();
        String requestBodyHash = "a".repeat(64);
        IncidentImportIdempotencyRecord record =
                IncidentImportIdempotencyRecord.reserve(
                        UUID.randomUUID(),
                        "idem-1",
                        requestBodyHash,
                        "/api/incidents/import",
                        "POST");
        mapper.insertImportIdempotencyRecord(record, NOW);
        assertThat(findIdempotencyRecord().isCompleted()).isFalse();

        // when: 처리 결과로 완료한다.
        record.complete(incidentId, "OPEN", 7L);
        mapper.completeImportIdempotencyRecord(record, 201, "{}", NOW);

        // then: 요청 내용은 그대로 두고 결과가 저장된다.
        IncidentImportIdempotencyRecord completed = findIdempotencyRecord();
        assertThat(completed.isCompleted()).isTrue();
        assertThat(completed.getId()).isEqualTo(record.getId());
        assertThat(completed.getRequestBodyHash()).isEqualTo(requestBodyHash);
        assertThat(completed.getResultEntityId()).isEqualTo(incidentId);
        assertThat(completed.getResultEntityStatus()).isEqualTo("OPEN");
        assertThat(completed.getResultEntityVersion()).isEqualTo(7L);
    }

    private UUID insertIncident() {
        UUID incidentId = UUID.randomUUID();
        mapper.insertIncident(
                IncidentRecord.builder()
                        .id(incidentId)
                        .sourceIncidentId(UUID.randomUUID())
                        .title("SSE sequence test")
                        .status("OPEN")
                        .openedAt(NOW)
                        .version(7L)
                        .build(),
                NOW);
        return incidentId;
    }

    private IncidentImportIdempotencyRecord findIdempotencyRecord() {
        return mapper.findImportIdempotencyRecord("idem-1", "/api/incidents/import", "POST")
                .orElseThrow();
    }
}
