package com.surimap.offlinepackage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import com.surimap.app.service.offlinepackage.OfflinePackageService;
import com.surimap.global.event.EventPublishRequest;
import com.surimap.offlinepackage.exception.OfflinePackageApiException;
import com.surimap.retention.purge.PurgeHook;
import com.surimap.retention.purge.PurgeHookName;
import com.surimap.retention.purge.PurgeHookRequest;
import com.surimap.retention.purge.PurgeHookResult;
import com.surimap.retention.purge.PurgeHookStatus;
import java.lang.reflect.Method;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

/** L6-T09A RED tests for S7 offline package purge hook and manifest payload sanitization. */
@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@DisplayName("L6-T09A offline package purge hook RED")
class OfflinePackagePurgeHookRedTest {

    private static final UUID INCIDENT_ID = UUID.fromString("77777777-0000-4000-8000-0000000009a1");
    private static final UUID PURGE_RUN_ID =
            UUID.fromString("77777777-0000-4000-8000-0000000009a2");
    private static final Instant CLOSED_AT = Instant.parse("2026-05-07T00:10:00Z");
    private static final Instant PURGE_DEADLINE_TS = Instant.parse("2026-05-08T00:10:00Z");
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-05-07T09:10:00+09:00");
    private static final String MANIFEST_ID = "77777777-0000-4000-8000-0000000009c1";
    private static final String OP_ID = "77777777-0000-4000-8000-0000000009c2";
    private static final String OVERALL_SEARCH_AREA_ID = "77777777-0000-4000-8000-0000000009c3";
    private static final String MANIFEST_V2_ID = "77777777-0000-4000-8000-0000000009c4";
    private static final UUID OTHER_INCIDENT_ID =
            UUID.fromString("77777777-0000-4000-8000-0000000009a3");
    private static final String OTHER_MANIFEST_ID = "77777777-0000-4000-8000-0000000009c5";

    @Autowired private ApplicationContext applicationContext;

    @Autowired private JdbcTemplate jdbcTemplate;

    @Autowired private OfflinePackageService offlinePackageService;

    @BeforeEach
    void resetPackageTables() {
        jdbcTemplate.update("DELETE FROM offline_package_manifest");
    }

    @Test
    @DisplayName("S7 exposes PackagePurgeHook through the S1-3 PurgeHook boundary")
    void exposesPackagePurgeHookThroughCommonPurgeHookBoundary() throws Exception {
        Class<?> hookType = packagePurgeHookType();

        assertThat(hookType.isInterface()).isTrue();
        Method purgeMethod =
                hookType.getMethod(
                        "purgeIncidentPackage",
                        UUID.class,
                        UUID.class,
                        Instant.class,
                        Instant.class);
        assertThat(purgeMethod.getReturnType()).isEqualTo(PurgeHookResult.class);

        assertThat(applicationContext.getBeansOfType(hookType))
                .as("S7 must provide a PackagePurgeHook bean for S1-3 to consume")
                .isNotEmpty();

        PurgeHook commonHook = packageHookFromS13Boundary();
        assertThat(commonHook.name()).isEqualTo(PurgeHookName.OFFLINE_PACKAGE);
    }

    @Test
    @DisplayName("파기 건수는 파기한 사건에서 이번에 payload를 정리한 manifest 버전 수다")
    void purge_sanitizesEveryManifestVersion_andReportsSanitizedManifestCount() {
        // given: 파기할 사건에 manifest 버전 2개, 다른 사건에 manifest 1개가 있다.
        seedManifest(MANIFEST_ID, INCIDENT_ID, 1);
        seedManifest(MANIFEST_V2_ID, INCIDENT_ID, 2);
        seedManifest(OTHER_MANIFEST_ID, OTHER_INCIDENT_ID, 1);

        // when
        PurgeHookResult result = packageHookFromS13Boundary().purge(purgeRequest());

        // then: 파기한 사건의 두 버전만 정리된다. 다른 사건의 manifest는 그대로다.
        assertThat(result.status()).isEqualTo(PurgeHookStatus.SUCCEEDED);
        assertThat(result.purgedCount()).isEqualTo(2);
        assertThat(result.retainedCount()).isZero();
        assertThat(result.errorCode()).isNull();
        assertThat(manifestPayloads(INCIDENT_ID))
                .hasSize(2)
                .allSatisfy(
                        payload ->
                                assertThat(payload)
                                        .doesNotContain(
                                                "missing_person",
                                                "missingPerson",
                                                "MISSING_PERSON_CACHE",
                                                "가상 실종자",
                                                "lastSeenLocationText",
                                                "photoObjectKey"));
        assertThat(manifestPayloads(OTHER_INCIDENT_ID))
                .singleElement()
                .satisfies(payload -> assertThat(payload).contains("가상 실종자"));
        assertManifestReadIsPackagePurged();
    }

    @Test
    @DisplayName("이미 파기한 사건을 다시 파기하면 파기 건수는 0이다")
    void purge_repeatedCall_reportsZeroAndKeepsSanitizedPayloads() {
        // given: 사건의 manifest 버전 2개를 한 번 파기했다.
        seedManifest(MANIFEST_ID, INCIDENT_ID, 1);
        seedManifest(MANIFEST_V2_ID, INCIDENT_ID, 2);
        PurgeHook hook = packageHookFromS13Boundary();
        hook.purge(purgeRequest());
        List<String> payloadsAfterFirst = manifestPayloads(INCIDENT_ID);

        // when
        PurgeHookResult second = hook.purge(purgeRequest());

        // then
        assertThat(second.status()).isEqualTo(PurgeHookStatus.SUCCEEDED);
        assertThat(second.purgedCount()).isZero();
        assertThat(second.retainedCount()).isZero();
        assertThat(second.errorCode()).isNull();
        assertThat(manifestPayloads(INCIDENT_ID)).isEqualTo(payloadsAfterFirst);
    }

    @Test
    @DisplayName(
            "post-purge SEARCH_AREA_CHANGED does not create a new manifest with missing_person data")
    void purgeHookPreventsPostPurgeManifestRevisionFromSearchAreaChanged() {
        seedManifest(MANIFEST_ID, INCIDENT_ID, 1);

        packageHookFromS13Boundary().purge(purgeRequest());
        offlinePackageService.consumeSearchAreaChanged(searchAreaChangedEvent());

        assertThat(manifestPayloads(INCIDENT_ID))
                .hasSize(1)
                .allSatisfy(
                        payload ->
                                assertThat(payload)
                                        .doesNotContain(
                                                "missing_person",
                                                "MISSING_PERSON_CACHE",
                                                "가상 실종자"));
        assertManifestReadIsPackagePurged();
    }

    private void assertManifestReadIsPackagePurged() {
        assertThatThrownBy(() -> offlinePackageService.manifest(INCIDENT_ID.toString(), null))
                .isInstanceOfSatisfying(
                        OfflinePackageApiException.class,
                        exception -> {
                            assertThat(exception.status()).isEqualTo(HttpStatus.GONE);
                            assertThat(exception.errorCode()).isEqualTo("package_purged");
                        });
    }

    private PurgeHook packageHookFromS13Boundary() {
        List<PurgeHook> hooks =
                applicationContext
                        .getBeanProvider(PurgeHook.class)
                        .orderedStream()
                        .filter(hook -> hook.name() == PurgeHookName.OFFLINE_PACKAGE)
                        .toList();
        assertThat(hooks)
                .as("S7 must register exactly one OFFLINE_PACKAGE PurgeHook for S1-3")
                .hasSize(1);
        return hooks.get(0);
    }

    private static Class<?> packagePurgeHookType() {
        for (String className :
                List.of(
                        "com.surimap.offlinepackage.purge.PackagePurgeHook",
                        "com.surimap.offlinepackage.PackagePurgeHook")) {
            try {
                return Class.forName(className);
            } catch (ClassNotFoundException ignored) {
                // Try the next local S7 package convention.
            }
        }
        fail("Expected S7 PackagePurgeHook contract type in com.surimap.offlinepackage(.purge)");
        throw new IllegalStateException("unreachable");
    }

    private static PurgeHookRequest purgeRequest() {
        return new PurgeHookRequest(INCIDENT_ID, PURGE_RUN_ID, CLOSED_AT, PURGE_DEADLINE_TS);
    }

    private void seedManifest(String manifestId, UUID incidentId, int manifestVersion) {
        jdbcTemplate.update(
                """
        INSERT INTO offline_package_manifest (
            id,
            incident_id,
            manifest_version,
            operational_period_id,
            overall_search_area_id,
            overall_search_area_version,
            manifest_hash,
            manifest_format_version,
            manifest_payload,
            expires_at,
            created_at,
            updated_at
        )
        VALUES (?, ?, ?, ?, ?, 1,
                'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa', 1,
                ?, ?, ?, ?)
        """,
                manifestId,
                incidentId.toString(),
                manifestVersion,
                OP_ID,
                OVERALL_SEARCH_AREA_ID,
                manifestPayloadWithMissingPerson(incidentId),
                NOW.plusHours(24),
                NOW,
                NOW);
    }

    private static String manifestPayloadWithMissingPerson(UUID incidentId) {
        return """
        {
          "incident": {"id": "%s", "status": "OPEN"},
          "missing_person": {
            "displayName": "가상 실종자",
            "photoObjectKey": "photo/missing-person/purge-target.jpg",
            "lastSeenLocationText": "무등산 서측 탐방로"
          },
          "packageItems": [
            {"itemKey": "missing-person:%s", "itemType": "MISSING_PERSON_CACHE"}
          ]
        }
        """
                .formatted(incidentId, incidentId);
    }

    private List<String> manifestPayloads(UUID incidentId) {
        return jdbcTemplate.queryForList(
                """
        SELECT manifest_payload
        FROM offline_package_manifest
        WHERE incident_id = ?
        ORDER BY manifest_version
        """,
                String.class,
                incidentId.toString());
    }

    private static EventPublishRequest searchAreaChangedEvent() {
        return EventPublishRequest.builder()
                .eventId(UUID.fromString("77777777-0000-4000-8000-0000000009b1"))
                .incidentId(INCIDENT_ID)
                .type("SEARCH_AREA_CHANGED")
                .payloadFormatVersion(1)
                .sourceEntityType("search_area")
                .sourceEntityId(UUID.fromString("77777777-0000-4000-8000-0000000009b2"))
                .occurredAt(CLOSED_AT.plusSeconds(60))
                .payload(
                        Map.of(
                                "id",
                                "osa-purge-l6-t09a-revised",
                                "incidentId",
                                INCIDENT_ID.toString(),
                                "areaLevel",
                                "OVERALL",
                                "version",
                                2,
                                "overallAreaHash",
                                "overall-area-hash-purge-revised"))
                .build();
    }
}
