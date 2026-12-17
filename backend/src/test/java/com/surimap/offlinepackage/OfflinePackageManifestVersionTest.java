package com.surimap.offlinepackage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.surimap.api.service.marker.MarkerService;
import com.surimap.common.auth.AccountType;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.OrganizationType;
import com.surimap.common.auth.Role;
import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import com.surimap.offlinepackage.service.LocalTileService;
import com.surimap.operationalperiod.query.OperationalPeriodQuery;
import com.surimap.support.auth.WithMockAccount;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@AutoConfigureMockMvc(addFilters = false)
@TestPropertySource(properties = "tileserver.mode=fixture")
@WithMockAccount(
        accountId = OfflinePackageManifestVersionTest.COMMANDER,
        accountType = AccountType.COMMAND,
        organizationType = OrganizationType.MISSING_TEAM,
        channel = Channel.WEB,
        roles = {Role.MISSING_TEAM_COMMANDER})
class OfflinePackageManifestVersionTest extends PostGisIntegrationTestSupport {

    static final String COMMANDER = "63000000-0000-0000-0000-000000007001";
    private static final Instant BASE_TS = Instant.parse("2026-12-02T00:00:00Z");
    private static final String OVERALL = polygon("126.90", "35.15", "126.94", "35.18");
    private static final String WIDER_OVERALL = polygon("126.89", "35.14", "126.95", "35.19");
    private static final String WEST = polygon("126.90", "35.15", "126.92", "35.18");
    private static final String EAST = polygon("126.92", "35.15", "126.94", "35.18");

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @MockitoSpyBean private OperationalPeriodQuery operationalPeriodQuery;
    @MockitoSpyBean private LocalTileService localTileService;
    @MockitoSpyBean private MarkerService markerService;

    private UUID incidentId;
    private UUID opId;
    private String overallId;

    @BeforeEach
    void createOverallSearchAreaAndManifest() throws Exception {
        // 사건마다 새 ID를 써서 앞 테스트의 사건 전체 구역과 섞이지 않게 한다.
        incidentId = UUID.randomUUID();
        opId = UUID.randomUUID();
        insertCommander();
        insertIncident();
        overallId =
                send(
                                post("/api/search-areas"),
                                """
                {"incidentId": "%s", "opId": "%s", "areaLevel": "OVERALL", "geometry": %s,
                 "clientTs": "2026-12-02T09:00:00+09:00"}
                """
                                        .formatted(incidentId, opId, OVERALL))
                        .path("id")
                        .asText();
        insertManifest();
        assertThat(manifestVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("열린 사건의 사건 전체 구역 도형을 API로 고치면 manifest 버전이 오른다")
    void overall_geometry_patched_raises_manifest_version() throws Exception {
        // when: 사건 전체 구역을 더 넓은 도형으로 고친다.
        patchGeometry(overallId, WIDER_OVERALL, 1);

        // then: manifest 버전이 한 번 오른다.
        assertThat(manifestVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("관서 구역과 팀 구역을 나누거나 고치면 manifest 버전이 오르지 않는다")
    void unit_and_team_areas_changed_keeps_manifest_version() throws Exception {
        // when: 관서 구역과 팀 구역을 차례로 나누고 고친다.
        JsonNode units = split(overallId, 1, WEST, EAST);
        String unitId = units.path("createdAreaIds").get(0).asText();
        patchGeometry(unitId, polygon("126.90", "35.15", "126.92", "35.17"), 1);
        JsonNode teams =
                split(
                        unitId,
                        2,
                        polygon("126.90", "35.15", "126.91", "35.17"),
                        polygon("126.91", "35.15", "126.92", "35.17"));
        patchGeometry(
                teams.path("createdAreaIds").get(0).asText(),
                polygon("126.90", "35.15", "126.91", "35.16"),
                1);

        // then: manifest 버전은 그대로다.
        assertThat(manifestVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("사건 전체 구역의 상태만 바꾸거나 같은 도형을 다시 저장하면 manifest 버전이 오르지 않는다")
    void overall_geometry_unchanged_keeps_manifest_version() throws Exception {
        // when: 같은 도형을 다시 저장한 뒤 상태만 바꾼다.
        patchGeometry(overallId, OVERALL, 1);
        completeOverall(2);

        // then: manifest 버전은 그대로다.
        assertThat(manifestVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("종료된 사건의 사건 전체 구역 변경 이벤트로는 manifest 버전이 오르지 않는다")
    void closed_incident_keeps_manifest_version() throws Exception {
        // given: 사건이 종료됐다.
        jdbcTemplate.update(
                "UPDATE incident SET status = 'CLOSED', closed_at = ? WHERE id = ?::uuid",
                Timestamp.from(BASE_TS.plusSeconds(60)),
                incidentId.toString());

        // when: 사건 전체 구역을 고친다.
        patchGeometry(overallId, WIDER_OVERALL, 1);

        // then: manifest 버전은 그대로다.
        assertThat(manifestVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("manifest 응답을 만드는 동안에도 사건 전체 구역의 도형을 고칠 수 있다")
    void overall_geometry_patched_while_manifest_is_built() throws Exception {
        // given: manifest를 요청한다. 서버에서 사건 전체 구역을 읽기 직전에 지휘관이 다른 스레드에서 사건 전체 구역을 고친다.
        // 도형을 고치는 요청이 10초 안에 끝나지 않으면 manifest 요청은 실패한다. 계속 진행하면 교착 상태가 생겨 테스트가 끝나지 않기 때문이다.
        ExecutorService executor =
                new DelegatingSecurityContextExecutorService(Executors.newSingleThreadExecutor());
        doAnswer(patchOverallOnce(executor)).when(operationalPeriodQuery).list(incidentId);

        try {
            // when & then: manifest를 요청하면 응답이 나온다.
            mockMvc.perform(manifestRequest()).andExpect(status().isOk());

            // then: 그동안 고친 도형으로 manifest 버전이 올랐다.
            assertThat(manifestVersion()).isEqualTo(2);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("manifest를 처음 만들며 타일을 조회하는 동안 사건 전체 구역의 도형을 고치면 manifest 버전이 오른다")
    void overall_geometry_patched_while_first_manifest_tiles_are_read() throws Exception {
        // given: 아직 manifest가 없는 사건에서, 타일을 조회하는 동안 지휘관이 사건 전체 구역을 고친다.
        deleteManifest();
        ExecutorService executor =
                new DelegatingSecurityContextExecutorService(Executors.newSingleThreadExecutor());
        doAnswer(patchOverallOnce(executor))
                .when(localTileService)
                .getTile(anyString(), anyInt(), anyInt(), anyInt());

        try {
            // when: manifest를 처음 요청한다.
            mockMvc.perform(manifestRequest())
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.manifestVersion", is(1)));

            // then: 그동안 고친 도형으로 manifest 버전이 올랐다.
            assertThat(manifestVersion()).isEqualTo(2);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("manifest를 처음 저장하기 직전에 사건 전체 구역의 도형을 고치면 고친 도형이 응답에 담긴다")
    void overall_geometry_patched_before_first_manifest_is_saved() throws Exception {
        // given: 아직 manifest가 없는 사건에서, 도형을 읽은 뒤 manifest를 저장하기 전에 지휘관이 사건 전체 구역을 고친다.
        deleteManifest();
        ExecutorService executor =
                new DelegatingSecurityContextExecutorService(Executors.newSingleThreadExecutor());
        doAnswer(patchOverallOnce(executor)).when(markerService).list(incidentId, null, null, null);

        try {
            // when & then: manifest를 요청하면 고친 도형이 담긴다.
            mockMvc.perform(manifestRequest())
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.overallSearchArea.polygon[0][0]", is(126.89)));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("사건 전체 구역이 ACTIVE가 아니면 manifest 요청은 고정 타일 대신 package_manifest_not_ready로 거절된다")
    void overall_not_active_returns_manifest_not_ready() throws Exception {
        // given: 사건 전체 구역이 완료됐다.
        completeOverall(1);

        // when & then: manifest를 요청한다.
        mockMvc.perform(manifestRequest())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("package_manifest_not_ready")))
                .andExpect(jsonPath("$.tileItems").doesNotExist());
    }

    private static String polygon(String west, String south, String east, String north) {
        return "{\"type\": \"Polygon\", \"coordinates\": [[[%1$s, %2$s], [%3$s, %2$s], [%3$s, %4$s], [%1$s, %4$s], [%1$s, %2$s]]]}"
                .formatted(west, south, east, north);
    }

    private void insertCommander() {
        jdbcTemplate.update(
                """
        INSERT INTO account (
          id, login_id, password_hash, display_name, account_type, organization_type, status,
          created_at, updated_at
        )
        VALUES (?::uuid, ?, '{noop}fixture', ?, 'COMMAND', 'MISSING_TEAM', 'ACTIVE', ?, ?)
        ON CONFLICT DO NOTHING
        """,
                COMMANDER,
                "acct-" + COMMANDER,
                "account " + COMMANDER,
                Timestamp.from(BASE_TS),
                Timestamp.from(BASE_TS));
    }

    private void insertIncident() {
        Timestamp base = Timestamp.from(BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO incident (
          id, source_incident_id, title, status, opened_at, version, created_at, updated_at
        )
        VALUES (?::uuid, gen_random_uuid(), 'Manifest version incident', 'OPEN', ?, 1, ?, ?)
        """,
                incidentId.toString(),
                base,
                base,
                base);
        jdbcTemplate.update(
                """
        INSERT INTO incident_assignment (
          id, incident_id, account_id, incident_role, assigned_at, created_at, updated_at
        )
        VALUES (gen_random_uuid(), ?::uuid, ?::uuid, 'MEMBER', ?, ?, ?)
        """,
                incidentId.toString(),
                COMMANDER,
                base,
                base,
                base);
        jdbcTemplate.update(
                """
        INSERT INTO operational_period (
          id, incident_id, sequence_number, status, reason, started_by_account_id,
          started_at, version, created_at, updated_at
        )
        VALUES (?::uuid, ?::uuid, 1, 'ACTIVE', 'INITIAL_IMPORT', ?::uuid, ?, 1, ?, ?)
        """,
                opId.toString(),
                incidentId.toString(),
                COMMANDER,
                base,
                base,
                base);
    }

    private JsonNode send(MockHttpServletRequestBuilder builder, String body) throws Exception {
        return objectMapper.readTree(
                mockMvc.perform(request(builder, body))
                        .andExpect(status().is2xxSuccessful())
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
    }

    private static MockHttpServletRequestBuilder request(
            MockHttpServletRequestBuilder builder, String body) {
        return builder.header("X-Client-Channel", "WEB")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private void insertManifest() {
        jdbcTemplate.update(
                """
        INSERT INTO offline_package_manifest (
          id, incident_id, manifest_version, operational_period_id, overall_search_area_id,
          overall_search_area_version, manifest_hash, manifest_format_version, manifest_payload,
          expires_at, created_at, updated_at
        )
        VALUES (gen_random_uuid(), ?::uuid, 1, ?::uuid, ?::uuid, 1, ?, 1, '{}'::jsonb, ?, ?, ?)
        """,
                incidentId.toString(),
                opId.toString(),
                overallId,
                "1".repeat(64),
                Timestamp.from(BASE_TS.plusSeconds(86_400)),
                Timestamp.from(BASE_TS),
                Timestamp.from(BASE_TS));
    }

    private int manifestVersion() {
        return jdbcTemplate.queryForObject(
                "SELECT MAX(manifest_version) FROM offline_package_manifest WHERE incident_id = ?::uuid",
                Integer.class,
                incidentId.toString());
    }

    private void patchGeometry(String areaId, String geometry, int version) throws Exception {
        send(
                patch("/api/search-areas/{searchAreaId}", areaId),
                """
        {"opId": "%s", "geometry": %s, "expectedVersion": %d,
         "clientTs": "2026-12-02T09:05:00+09:00"}
        """
                        .formatted(opId, geometry, version));
    }

    private JsonNode split(String areaId, int version, String first, String second)
            throws Exception {
        return send(
                post("/api/search-areas/{searchAreaId}/split", areaId),
                """
        {"opId": "%s", "children": [%s, %s], "expectedVersion": %d,
         "clientTs": "2026-12-02T09:05:00+09:00"}
        """
                        .formatted(opId, first, second, version));
    }

    private void completeOverall(int version) throws Exception {
        send(
                patch("/api/search-areas/{searchAreaId}", overallId),
                """
        {"opId": "%s", "nextStatus": "COMPLETED", "expectedVersion": %d,
         "clientTs": "2026-12-02T09:10:00+09:00"}
        """
                        .formatted(opId, version));
    }

    private Answer<Object> patchOverallOnce(ExecutorService executor) {
        AtomicBoolean patchRequested = new AtomicBoolean();
        return invocation -> {
            if (patchRequested.compareAndSet(false, true)) {
                executor.submit(
                                () -> {
                                    patchGeometry(overallId, WIDER_OVERALL, 1);
                                    return null;
                                })
                        .get(10, TimeUnit.SECONDS);
            }
            return invocation.callRealMethod();
        };
    }

    private MockHttpServletRequestBuilder manifestRequest() {
        return get("/api/incidents/{incidentId}/offline-package/manifest", incidentId)
                .header("X-Client-Channel", "WEB");
    }

    private void deleteManifest() {
        jdbcTemplate.update(
                "DELETE FROM offline_package_manifest WHERE incident_id = ?::uuid",
                incidentId.toString());
    }
}
