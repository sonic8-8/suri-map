package com.surimap.incident;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.surimap.incident.lifecycle.IncidentLifecycleGuard;
import com.surimap.incident.lifecycle.IncidentLifecycleGuardException;
import com.surimap.incident.lifecycle.IncidentLifecycleQuery;
import com.surimap.incident.lifecycle.IncidentLifecycleSnapshot;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

@DisplayName("L1-T02 사건 lifecycle guard 정책")
class IncidentLifecycleGuardPolicyTest {

    private static final UUID INCIDENT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaa0001");

    private static final Instant CLOSED_AT = Instant.parse("2026-12-20T03:00:00Z");

    private final FakeIncidentLifecycleQuery query = new FakeIncidentLifecycleQuery();
    private final IncidentLifecycleGuard guard = new IncidentLifecycleGuard(query);

    @Test
    @DisplayName("OPEN 사건은 write guard를 통과하고 상태와 version을 보존한다")
    void openIncidentAllowsDomainWrite() {
        IncidentLifecycleSnapshot open =
                new IncidentLifecycleSnapshot(INCIDENT_ID, "OPEN", 1L, null);
        query.next = Optional.of(open);

        IncidentLifecycleSnapshot actual = guard.requireOpen(INCIDENT_ID);

        assertThat(actual).isEqualTo(open);
    }

    @Test
    @DisplayName("CLOSED 사건은 409 incident_closed로 거부한다")
    void closedIncidentRejectsDomainWriteWithIncidentClosed() {
        query.next =
                Optional.of(new IncidentLifecycleSnapshot(INCIDENT_ID, "CLOSED", 3L, CLOSED_AT));

        assertThatThrownBy(() -> guard.requireOpen(INCIDENT_ID))
                .isInstanceOfSatisfying(
                        IncidentLifecycleGuardException.class,
                        exception -> {
                            assertThat(exception.error()).isEqualTo("incident_closed");
                            assertThat(exception.status()).isEqualTo(HttpStatus.CONFLICT);
                        });
    }

    @Test
    @DisplayName("OPEN 전 상태는 409 incident_bootstrapping으로 거부한다")
    void bootstrappingIncidentRejectsDomainWriteWithIncidentBootstrapping() {
        query.next =
                Optional.of(new IncidentLifecycleSnapshot(INCIDENT_ID, "BOOTSTRAPPING", 1L, null));

        assertThatThrownBy(() -> guard.requireOpen(INCIDENT_ID))
                .isInstanceOfSatisfying(
                        IncidentLifecycleGuardException.class,
                        exception -> {
                            assertThat(exception.error()).isEqualTo("incident_bootstrapping");
                            assertThat(exception.status()).isEqualTo(HttpStatus.CONFLICT);
                        });
    }

    @ParameterizedTest(name = "기록 시각: {0}")
    @ValueSource(strings = {"2026-12-20T02:59:59.999Z", "2026-12-20T03:00:00Z"})
    @DisplayName("기록 시각이 사건 종료 시각보다 이르거나 같으면 종료된 사건에서도 통과한다")
    void closed_incident_allows_record_made_until_close(Instant recordedAt) {
        // given
        IncidentLifecycleSnapshot closed =
                new IncidentLifecycleSnapshot(INCIDENT_ID, "CLOSED", 3L, CLOSED_AT);
        query.next = Optional.of(closed);

        // when & then
        assertThat(guard.requireOpenOrRecordedBeforeClose(INCIDENT_ID, recordedAt))
                .isEqualTo(closed);
    }

    @Test
    @DisplayName("기록 시각이 사건 종료 시각보다 뒤이거나 없으면 409 incident_closed로 거부한다")
    void closed_incident_rejects_record_after_close_or_without_time() {
        // given
        query.next =
                Optional.of(new IncidentLifecycleSnapshot(INCIDENT_ID, "CLOSED", 3L, CLOSED_AT));

        // when & then
        for (Instant recordedAt : new Instant[] {CLOSED_AT.plusNanos(1_000), null}) {
            assertThatThrownBy(
                            () -> guard.requireOpenOrRecordedBeforeClose(INCIDENT_ID, recordedAt))
                    .isInstanceOfSatisfying(
                            IncidentLifecycleGuardException.class,
                            exception ->
                                    assertThat(exception.error()).isEqualTo("incident_closed"));
        }
    }

    private static final class FakeIncidentLifecycleQuery implements IncidentLifecycleQuery {

        private Optional<IncidentLifecycleSnapshot> next = Optional.empty();

        @Override
        public Optional<IncidentLifecycleSnapshot> findByIncidentId(UUID incidentId) {
            return next;
        }
    }
}
