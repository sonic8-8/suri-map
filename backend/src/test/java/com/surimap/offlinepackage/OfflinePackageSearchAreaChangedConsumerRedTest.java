package com.surimap.offlinepackage;

import static org.assertj.core.api.Assertions.assertThat;

import com.surimap.global.event.CapturingEventPublisher;
import com.surimap.global.event.EventPublishRequest;
import com.surimap.maparea.fixture.BoundaryAreaFixtures;
import com.surimap.offlinepackage.consumer.SearchAreaChangedConsumer;
import com.surimap.offlinepackage.fixture.OfflinePackageManifestDbFixtureSupport;
import com.surimap.offlinepackage.fixture.OfflinePackageManifestFixtures;
import com.surimap.policephone.PolicePhoneDbFixtureSupport;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

/** L6-T07 RED: S7 consumes S2 SEARCH_AREA_CHANGED and creates the next manifest version. */
@SpringBootTest(properties = "tileserver.mode=fixture")
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@DisplayName("L6-T07 SEARCH_AREA_CHANGED offline package manifest consumer RED")
class OfflinePackageSearchAreaChangedConsumerRedTest {

    private static final int NEXT_MANIFEST_VERSION =
            OfflinePackageManifestFixtures.MANIFEST_VERSION + 1;
    private static final String NEXT_MANIFEST_ID = "b1adca4f-cb23-4539-18bf-d2045ad0ffe4";
    private static final OffsetDateTime SERVER_TS =
            OffsetDateTime.parse("2026-04-28T09:00:41+09:00");

    @Autowired private SearchAreaChangedConsumer searchAreaChangedConsumer;

    @Autowired private CapturingEventPublisher eventHub;

    @Autowired private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void seedPackageFixture() {
        // 사건 종료 확인에서 읽는 테이블이다. 테스트용 H2 migration에는 없어서 여기서 만든다.
        // 다른 테스트와 H2를 같이 쓰므로 IncidentCloseCommandContractTest와 같은 정의로 만든다.
        // 같은 이유로 남아 있는 종료 사건도 지운다.
        jdbcTemplate.execute(
                """
        CREATE TABLE IF NOT EXISTS "incident" (
          id VARCHAR(36) PRIMARY KEY, source_incident_id UUID NOT NULL UNIQUE,
          title VARCHAR(200) NOT NULL, status VARCHAR(32) NOT NULL,
          opened_at TIMESTAMP WITH TIME ZONE, closed_at TIMESTAMP WITH TIME ZONE,
          closed_by_account_id VARCHAR(36), version BIGINT NOT NULL,
          created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL
        )
        """);
        jdbcTemplate.update(
                "DELETE FROM \"incident\" WHERE id = ?",
                OfflinePackageManifestFixtures.INCIDENT_ID);
        PolicePhoneDbFixtureSupport.ensureGuardFixtures(jdbcTemplate);
        eventHub.reset();
        // 이전 manifest를 넣는다.
        OfflinePackageManifestDbFixtureSupport.replaceWithFixedManifest(jdbcTemplate);
    }

    @Test
    @DisplayName("전체 구역이 바뀐 이벤트를 두 번 소비해도 새 manifest 버전은 한 번만 만들어진다")
    void search_area_changed_creates_next_manifest_version_once() {
        // given
        OffsetDateTime beforeRevision = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);

        // when: 전체 구역 변경 이벤트를 소비한다.
        invokeSearchAreaChangedConsumer(searchAreaChangedEvent());

        // then: 현재 manifest는 새 버전이다. 만료 시각도 새로 정해진다.
        assertThat(currentManifestVersion()).isEqualTo(NEXT_MANIFEST_VERSION);
        assertNextManifestExpiresAfter(beforeRevision);

        // then: 같은 이벤트를 다시 소비해도 manifest 버전은 그대로다.
        invokeSearchAreaChangedConsumer(searchAreaChangedEvent());
        assertThat(currentManifestVersion()).isEqualTo(NEXT_MANIFEST_VERSION);
    }

    private void invokeSearchAreaChangedConsumer(EventPublishRequest event) {
        searchAreaChangedConsumer.consume(event);
    }

    private static EventPublishRequest searchAreaChangedEvent() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", BoundaryAreaFixtures.OVERALL_AREA_ID.toString());
        payload.put("incidentId", OfflinePackageManifestFixtures.INCIDENT_ID);
        payload.put("status", "ACTIVE");
        payload.put("version", BoundaryAreaFixtures.OVERALL_AREA_VERSION);
        payload.put("sequence", BoundaryAreaFixtures.OVERALL_AREA_EVENT_SEQUENCE);
        payload.put("opId", UUID.randomUUID().toString());
        payload.put("areaLevel", "OVERALL");
        payload.put("overallAreaHash", "overall-area-hash-precinct-revised");
        payload.put("serverTs", SERVER_TS.toString());
        return EventPublishRequest.builder()
                .eventId(stableUuid("event:" + BoundaryAreaFixtures.OVERALL_AREA_EVENT_ID))
                .incidentId(stableUuid("incident:" + OfflinePackageManifestFixtures.INCIDENT_ID))
                .type("SEARCH_AREA_CHANGED")
                .payloadFormatVersion(1)
                .sourceEntityType("search_area")
                .sourceEntityId(stableUuid("search_area:" + BoundaryAreaFixtures.OVERALL_AREA_ID))
                .occurredAt(SERVER_TS.toInstant())
                .payload(payload)
                .build();
    }

    private static UUID stableUuid(String source) {
        return UUID.nameUUIDFromBytes(source.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private Integer currentManifestVersion() {
        return jdbcTemplate.queryForObject(
                "SELECT MAX(manifest_version) FROM offline_package_manifest WHERE incident_id = ?",
                Integer.class,
                OfflinePackageManifestFixtures.INCIDENT_ID);
    }

    private void assertNextManifestExpiresAfter(OffsetDateTime beforeRevision) {
        OffsetDateTime expiresAt =
                jdbcTemplate.queryForObject(
                        """
            SELECT expires_at
            FROM offline_package_manifest
            WHERE id = ?::uuid
            """,
                        OffsetDateTime.class,
                        NEXT_MANIFEST_ID);

        assertThat(expiresAt).isAfter(beforeRevision);
    }

    @TestConfiguration
    static class EventHubCaptureConfig {

        @Bean
        @Primary
        CapturingEventPublisher mockEventHub() {
            return new CapturingEventPublisher();
        }
    }
}
