package com.surimap.api.controller.path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
class SearchPathSegmentApiTest extends PostGisIntegrationTestSupport {

    private static final String INCIDENT_ID = "10000000-0000-0000-0000-000000010401";
    private static final String OP_ID = "70000000-0000-0000-0000-000000010401";
    private static final String FIELD_ACCOUNT_ID = "62000000-0000-0000-0000-000000010401";
    private static final String COMMANDER_ID = "63000000-0000-0000-0000-000000010401";
    private static final String ASSIGNMENT_ID = "61000000-0000-0000-0000-000000010401";
    private static final String DUTY_SHIFT_ID = "60000000-0000-0000-0000-000000010401";
    private static final String PATH_ID = "81000000-0000-0000-0000-000000010401";
    private static final String SEGMENT_ID = "82000000-0000-0000-0000-000000010401";
    private static final String COMMANDER_TOKEN = "header.segment-api-commander.signature";
    private static final Timestamp BASE_TS = Timestamp.from(Instant.parse("2026-12-19T00:00:00Z"));

    @Autowired private MockMvc mockMvc;
    @MockitoBean private JwtDecoder jwtDecoder;

    @BeforeEach
    void seedIncidentWithSegment() {
        jdbcTemplate.execute(
                """
        TRUNCATE TABLE
          location_data_access_audit, event_dispatch_job, idempotency_record,
          search_path_segment, search_path, duty_shift, operational_period,
          incident_assignment, account, incident
        CASCADE
        """);
        // 지휘 계정과 같은 조직 유형의 현장 계정이 사건에 배정돼 있어 웹 지휘 계정에 사건 권한이 있다.
        jdbcTemplate.update(
                """
        INSERT INTO account (
          id, login_id, password_hash, display_name, account_type, organization_type, status,
          created_at, updated_at
        )
        VALUES
          (?::uuid, 'acct-segment-field', '{noop}fixture', '현장 계정', 'TEAM',
           'POLICE_SUBSTATION', 'ACTIVE', ?, ?),
          (?::uuid, 'acct-segment-command', '{noop}fixture', '지휘 계정', 'COMMAND',
           'POLICE_SUBSTATION', 'ACTIVE', ?, ?)
        """,
                FIELD_ACCOUNT_ID,
                BASE_TS,
                BASE_TS,
                COMMANDER_ID,
                BASE_TS,
                BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO incident (
          id, source_incident_id, title, status, opened_at, version, created_at, updated_at
        )
        VALUES (?::uuid, gen_random_uuid(), 'Search path segment incident', 'OPEN', ?, 1, ?, ?)
        """,
                INCIDENT_ID,
                BASE_TS,
                BASE_TS,
                BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO operational_period (
          id, incident_id, sequence_number, status, reason, started_by_account_id,
          started_at, version, created_at, updated_at
        )
        VALUES (?::uuid, ?::uuid, 1, 'ACTIVE', 'INITIAL_IMPORT', ?::uuid, ?, 1, ?, ?)
        """,
                OP_ID,
                INCIDENT_ID,
                COMMANDER_ID,
                BASE_TS,
                BASE_TS,
                BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO incident_assignment (
          id, incident_id, account_id, incident_role, assigned_at, created_at, updated_at
        )
        VALUES (?::uuid, ?::uuid, ?::uuid, 'MEMBER', ?, ?, ?)
        """,
                ASSIGNMENT_ID,
                INCIDENT_ID,
                FIELD_ACCOUNT_ID,
                BASE_TS,
                BASE_TS,
                BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO duty_shift (
          id, operational_period_id, incident_assignment_id, status,
          started_by_account_id, started_at, version, created_at, updated_at
        )
        VALUES (?::uuid, ?::uuid, ?::uuid, 'ACTIVE', ?::uuid, ?, 1, ?, ?)
        """,
                DUTY_SHIFT_ID,
                OP_ID,
                ASSIGNMENT_ID,
                FIELD_ACCOUNT_ID,
                BASE_TS,
                BASE_TS,
                BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO search_path (
          id, duty_shift_id, account_id, status, started_at, geometry,
          version, created_at, updated_at
        )
        VALUES (
          ?::uuid, ?::uuid, ?::uuid, 'RECORDING', ?,
          ST_GeomFromText('LINESTRING(126.91 35.16,126.92 35.17)', 4326),
          1, ?, ?
        )
        """,
                PATH_ID,
                DUTY_SHIFT_ID,
                FIELD_ACCOUNT_ID,
                BASE_TS,
                BASE_TS,
                BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO search_path_segment (
          id, search_path_id, start_point_order, end_point_order, last_changed_path_version,
          movement_type, movement_type_source, geometry, version, started_at, ended_at
        )
        VALUES (
          ?::uuid, ?::uuid, 0, 1, 1, 'FOOT', 'AUTO',
          ST_GeomFromText('LINESTRING(126.91 35.16,126.92 35.17)', 4326), 1, ?, ?
        )
        """,
                SEGMENT_ID,
                PATH_ID,
                BASE_TS,
                BASE_TS);
        when(jwtDecoder.decode(COMMANDER_TOKEN))
                .thenReturn(
                        Jwt.withTokenValue(COMMANDER_TOKEN)
                                .header("alg", "RS256")
                                .claim("accountId", COMMANDER_ID)
                                .claim("accountType", "COMMAND")
                                .claim("organizationType", "POLICE_SUBSTATION")
                                .claim("realm_access", Map.of("roles", List.of("COMMANDER")))
                                .build());
    }

    @Test
    @DisplayName("사건 권한이 있는 웹 지휘 계정이 경로 구간 이동 유형 보정을 요청하면 보정 API가 없어 404나 405가 응답된다")
    void web_commander_with_incident_access_gets_not_found_or_not_allowed_for_segment_correction()
            throws Exception {
        // given: 같은 계정과 헤더로 수색 경로를 조회해 사건 권한과 실제 구간을 확인한다.
        mockMvc.perform(
                        get("/api/search-paths")
                                .param("incidentId", INCIDENT_ID)
                                .header("Authorization", "Bearer " + COMMANDER_TOKEN)
                                .header("X-Client-Channel", "WEB"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths[0].segments[0].id", is(SEGMENT_ID)));

        // when & then: 그 구간의 이동 유형 보정을 요청한다.
        mockMvc.perform(
                        patch("/api/search-path-segments/{searchPathSegmentId}", SEGMENT_ID)
                                .header("Authorization", "Bearer " + COMMANDER_TOKEN)
                                .header("X-Client-Channel", "WEB")
                                .header("Idempotency-Key", "idem-segment-correction-removed")
                                .contentType("application/json")
                                .content(
                                        """
                    {"movementType":"VEHICLE","reason":"manual correction"}
                    """))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(404, 405));

        // then: 구간의 이동 유형과 출처, 버전이 바뀌지 않는다.
        Map<String, Object> segment =
                jdbcTemplate.queryForMap(
                        """
            SELECT movement_type, movement_type_source, version, corrected_by_account_id
            FROM search_path_segment WHERE id = ?::uuid
            """,
                        SEGMENT_ID);
        assertThat(segment)
                .containsEntry("movement_type", "FOOT")
                .containsEntry("movement_type_source", "AUTO")
                .containsEntry("version", 1L)
                .containsEntry("corrected_by_account_id", null);
    }
}
