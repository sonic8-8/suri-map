package com.surimap.retention.purge;

import static org.assertj.core.api.Assertions.assertThat;

import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

class PurgeRunRepositoryTest extends PostGisIntegrationTestSupport {

    private static final Instant CLOSED_AT = Instant.parse("2026-04-28T01:45:00Z");

    @Autowired private PurgeRunRepository repository;

    @Test
    @DisplayName("같은 사건의 파기 실행은 한 번만 저장되고 처음 저장한 값으로 조회된다")
    void create_twice_keeps_first_run() {
        // given: 24시간 뒤 파기하는 정책으로 저장한 파기 실행
        UUID incidentId = UUID.randomUUID();
        IncidentDataPurgeRun created =
                repository.createIfAbsent(
                        incidentId, CLOSED_AT, PurgeEnvironmentPolicy.DEMO_24H_SOFT_DELETE);

        // when: 같은 사건을 다른 종료 시각과 정책으로 다시 저장
        repository.createIfAbsent(
                incidentId, CLOSED_AT.plusSeconds(60), PurgeEnvironmentPolicy.PRODUCTION_IMMEDIATE);

        // then: 처음 저장한 값이 그대로 조회됨
        IncidentDataPurgeRun found = repository.findByIncidentId(incidentId).orElseThrow();
        assertThat(found.getPurgeRunId()).isEqualTo(created.getPurgeRunId());
        assertThat(found.getIncidentId()).isEqualTo(incidentId);
        assertThat(found.getStatus()).isEqualTo(IncidentDataPurgeStatus.PENDING);
        assertThat(found.getClosedAt()).isEqualTo(CLOSED_AT);
        assertThat(found.getPurgeDeadlineTs()).isEqualTo(Instant.parse("2026-04-29T01:45:00Z"));
        assertThat(found.getCompletedAt()).isNull();
        assertThat(found.getLastErrorCode()).isNull();
        assertThat(found.getVersion()).isEqualTo(1L);
        assertThat(found.getEnvironmentPolicy())
                .isEqualTo(PurgeEnvironmentPolicy.DEMO_24H_SOFT_DELETE);
        assertThat(found.getLocalPurgeState()).isEqualTo(LocalPurgeState.PURGE_PENDING);
    }

    @ParameterizedTest
    @CsvSource({
        "RUNNING, , , PURGE_PENDING",
        "WAITING_FOR_SYNC, , local_sync_waiting, WAITING_FOR_SYNC",
        "FAILED_RETRYABLE, , hook_failed, FAILED_RETRYABLE",
        "COMPLETED, 2026-04-28T02:00:00Z, , LOCAL_PURGED"
    })
    @DisplayName("상태를 바꾼 파기 실행은 버전이 1 오르고 바꾼 값으로 조회된다")
    void save_transitioned_run_persists_changed_values(
            IncidentDataPurgeStatus status,
            Instant completedAt,
            String lastErrorCode,
            LocalPurgeState localPurgeState) {
        // given: 저장한 파기 실행
        UUID incidentId = UUID.randomUUID();
        IncidentDataPurgeRun created =
                repository.createIfAbsent(
                        incidentId, CLOSED_AT, PurgeEnvironmentPolicy.PRODUCTION_IMMEDIATE);

        // when: 상태를 바꿔 저장
        repository.save(created.transition(status, completedAt, lastErrorCode));

        // then: 바꾼 값이 조회되고 종료 시각과 파기 기한은 유지됨
        IncidentDataPurgeRun found = repository.findByIncidentId(incidentId).orElseThrow();
        assertThat(found.getStatus()).isEqualTo(status);
        assertThat(found.getCompletedAt()).isEqualTo(completedAt);
        assertThat(found.getLastErrorCode()).isEqualTo(lastErrorCode);
        assertThat(found.getLocalPurgeState()).isEqualTo(localPurgeState);
        assertThat(found.getVersion()).isEqualTo(2L);
        assertThat(found.getClosedAt()).isEqualTo(CLOSED_AT);
        assertThat(found.getPurgeDeadlineTs()).isEqualTo(created.getPurgeDeadlineTs());
    }
}
