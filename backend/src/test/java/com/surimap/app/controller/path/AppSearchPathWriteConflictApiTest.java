package com.surimap.app.controller.path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.surimap.common.auth.AccountType;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.OrganizationType;
import com.surimap.common.auth.Role;
import com.surimap.common.auth.SuriMapAuthentication;
import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@AutoConfigureMockMvc(addFilters = false)
@DisplayName("한 계정은 한 번에 한 사건만 수색한다")
@Sql(scripts = "/sql/path/search-path-context.sql")
@Sql(
        statements =
                "TRUNCATE TABLE duty_shift, operational_period, incident_assignment, incident, account CASCADE",
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class AppSearchPathWriteConflictApiTest extends PostGisIntegrationTestSupport {

    private static final UUID INCIDENT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaa0001");
    private static final UUID OP_ID = UUID.fromString("65000000-0000-0000-0000-000000002621");
    private static final UUID ACCOUNT_ID = UUID.fromString("62000000-0000-0000-0000-000000002621");
    private static final UUID PATH_ID = UUID.fromString("71000000-0000-0000-0000-000000007501");
    private static final UUID OTHER_INCIDENT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000007501");
    private static final UUID OTHER_OP_ID = UUID.fromString("65000000-0000-0000-0000-000000007501");
    private static final UUID OTHER_DUTY_SHIFT_ID =
            UUID.fromString("60000000-0000-0000-0000-000000007501");
    private static final UUID OTHER_PATH_ID =
            UUID.fromString("71000000-0000-0000-0000-000000007502");

    @Autowired private MockMvc mockMvc;

    @BeforeEach
    void seedSearchInOtherIncident() {
        jdbcTemplate.update(
                """
                INSERT INTO incident
                    (id, source_incident_id, title, status, opened_at, version, created_at, updated_at)
                SELECT ?, gen_random_uuid(), 'Other incident', 'OPEN', opened_at, version, created_at, updated_at FROM incident
                WHERE id = ?
                """,
                OTHER_INCIDENT_ID,
                INCIDENT_ID);
        jdbcTemplate.update(
                """
                INSERT INTO operational_period
                    (id, incident_id, sequence_number, status, reason, started_by_account_id, started_at, created_at, updated_at)
                SELECT ?, ?, 1, 'ACTIVE', reason, started_by_account_id, started_at, created_at, updated_at
                FROM operational_period WHERE id = ?
                """,
                OTHER_OP_ID,
                OTHER_INCIDENT_ID,
                OP_ID);
        jdbcTemplate.update(
                """
                INSERT INTO incident_assignment (id, incident_id, account_id, incident_role, assigned_at, created_at, updated_at)
                SELECT '61000000-0000-0000-0000-000000007501', ?, account_id, incident_role, assigned_at, created_at, updated_at
                FROM incident_assignment WHERE account_id = ?
                """,
                OTHER_INCIDENT_ID,
                ACCOUNT_ID);
        // 공용 시드의 근무를 다른 사건으로 옮겨, 현재 사건에는 근무가 없는 상태로 시작한다.
        jdbcTemplate.update(
                """
                UPDATE duty_shift
                SET id = ?, operational_period_id = ?,
                    incident_assignment_id = '61000000-0000-0000-0000-000000007501'
                WHERE id = '60000000-0000-0000-0000-000000002621'
                """,
                OTHER_DUTY_SHIFT_ID,
                OTHER_OP_ID);
        jdbcTemplate.update(
                """
                INSERT INTO search_path (id, duty_shift_id, account_id, status, started_at)
                VALUES (?, ?, ?, 'RECORDING', '2026-04-28T00:00:00Z')
                """,
                OTHER_PATH_ID,
                OTHER_DUTY_SHIFT_ID,
                ACCOUNT_ID);
    }

    @AfterEach
    void clearAuthentication() {
        TestSecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @ValueSource(strings = {"RECORDING", "PAUSED"})
    @DisplayName("근무를 종료하면 그 사건의 끝나지 않은 수색 경로도 끝나 다른 사건에서 수색을 시작할 수 있다")
    void ending_duty_shift_ends_search_path_and_allows_other_incident(String pathStatus)
            throws Exception {
        // given: 다른 사건에서 기록 중이거나 일시정지한 수색 경로가 있다.
        jdbcTemplate.update(
                "UPDATE search_path SET status = ? WHERE id = ?", pathStatus, OTHER_PATH_ID);

        // when: 다른 사건의 근무를 종료한다.
        MockHttpServletResponse ended = endOtherDutyShift();

        // then: 수색 경로가 함께 끝나고, 현재 사건의 근무와 수색 경로와 좌표가 저장된다.
        assertThat(ended.getStatus()).isEqualTo(200);
        assertThat(statusOf("duty_shift", OTHER_DUTY_SHIFT_ID)).isEqualTo("ENDED");
        assertThat(statusOf("search_path", OTHER_PATH_ID)).isEqualTo("ENDED");
        assertSearchStarts();
    }

    @Test
    @DisplayName("근무를 종료한 뒤에도 배정된 사건은 목록과 상세에서 조회된다")
    void incident_is_still_listed_after_duty_shift_end() throws Exception {
        // given
        assertAccepted(endOtherDutyShift(), 200);

        // when
        MockHttpServletResponse list = sendFromApp(get("/api/incidents"), "list", "");
        MockHttpServletResponse detail =
                sendFromApp(get("/api/incidents/{id}", OTHER_INCIDENT_ID), "detail", "");

        // then
        assertAccepted(list, 200);
        assertThat(list.getContentAsString()).contains(OTHER_INCIDENT_ID.toString());
        assertAccepted(detail, 200);
        assertThat(detail.getContentAsString()).contains(OTHER_INCIDENT_ID.toString());
    }

    @Test
    @DisplayName("다른 사건에서 근무 중이면 근무 시작이 거절되고 다른 사건의 근무와 수색 경로는 그대로 남는다")
    void duty_shift_start_is_rejected_while_on_duty_in_other_incident() throws Exception {
        // when: 다른 사건의 근무를 종료하지 않고 현재 사건의 근무를 시작한다.
        MockHttpServletResponse started = startDutyShift();

        // then
        assertWriteConflict(started);
        assertThat(statusOf("duty_shift", OTHER_DUTY_SHIFT_ID)).isEqualTo("ACTIVE");
        assertThat(statusOf("search_path", OTHER_PATH_ID)).isEqualTo("RECORDING");
        assertThat(count("duty_shift")).isEqualTo(1);
    }

    @Test
    @DisplayName("다른 사건에서 근무 중이면 그 사건의 수색 경로가 끝났어도 수색 경로 시작과 첫 좌표 묶음이 거절된다")
    void search_path_start_is_rejected_while_on_duty_in_other_incident() throws Exception {
        // given: 다른 사건의 수색 경로만 끝났고, 두 사건에 진행 중인 근무가 있다.
        jdbcTemplate.update(
                "UPDATE search_path SET status = 'ENDED', ended_at = now() WHERE id = ?",
                OTHER_PATH_ID);
        insertActiveDutyShift();

        // when & then
        assertWriteConflict(startSearchPath());
        assertWriteConflict(appendPoints());
        assertThat(count("search_path")).isEqualTo(1);
    }

    @Test
    @DisplayName("다른 사건에서 근무 중이어도 이전 수색 차수의 늦게 도착한 근무와 수색 경로는 저장된다")
    void late_previous_period_records_are_saved_while_on_duty_in_other_incident() throws Exception {
        // given: 현재 사건에 새 수색 차수가 열려, 보낼 기록의 수색 차수가 이전 수색 차수가 됐다.
        jdbcTemplate.update(
                "UPDATE operational_period SET status = 'ENDED', ended_at = '2026-04-28T01:00:00Z' WHERE id = ?",
                OP_ID);
        jdbcTemplate.update(
                """
                INSERT INTO operational_period
                    (id, incident_id, sequence_number, status, reason, started_by_account_id, started_at, created_at, updated_at)
                VALUES (gen_random_uuid(), ?, 2, 'ACTIVE', 'INITIAL_IMPORT', ?, '2026-04-28T01:00:00Z', now(), now())
                """,
                INCIDENT_ID,
                ACCOUNT_ID);

        // when & then
        assertSearchStarts();
        assertThat(statusOf("search_path", PATH_ID)).isEqualTo("ENDED");
    }

    @Test
    @DisplayName("지휘관이 사건을 종료하면 남은 근무와 수색 경로가 함께 끝나 다른 사건에서 수색을 시작할 수 있다")
    void commander_close_ends_duty_shift_and_search_path() throws Exception {
        // given: 다른 사건에 실종팀 지휘관이 배정돼 있다.
        jdbcTemplate.update(
                """
                INSERT INTO incident_assignment (id, incident_id, account_id, incident_role, assigned_at, created_at, updated_at)
                VALUES (gen_random_uuid(), ?, '63000000-0000-0000-0000-000000002621', 'INCIDENT_COMMANDER', now(), now(), now())
                """,
                OTHER_INCIDENT_ID);

        // when: 실종팀 지휘관이 다른 사건을 종료한다.
        TestSecurityContextHolder.setAuthentication(
                new SuriMapAuthentication(
                        "63000000-0000-0000-0000-000000002621",
                        AccountType.TEAM,
                        OrganizationType.MISSING_TEAM,
                        Channel.WEB,
                        null,
                        List.of(new SimpleGrantedAuthority(Role.MISSING_TEAM_COMMANDER.name()))));
        MockHttpServletResponse closed =
                send(
                        post("/api/incidents/{id}/close", OTHER_INCIDENT_ID)
                                .header("X-Client-Channel", "WEB"),
                        "incident-close",
                        """
                        {"closeReason":"SC12_COMPLETE","confirmPersonalDataRemoval":true}
                        """);

        // then
        assertAccepted(closed, 200);
        assertOtherSearchEnded();
        assertSearchStarts();
    }

    @Test
    @DisplayName("112 연동으로 사건이 종료돼도 남은 근무와 수색 경로가 함께 끝나 다른 사건에서 수색을 시작할 수 있다")
    void mock112_close_ends_duty_shift_and_search_path() throws Exception {
        // when: 종료한 계정 없이 112 연동으로 다른 사건이 종료된다.
        MockHttpServletResponse closed =
                send(
                        post("/api/internal/mock-112/events")
                                .header("X-Client-Channel", "INTERNAL"),
                        "mock112-close",
                        """
                        {"eventId":"mock112:INCIDENT_CLOSED:%1$s","eventType":"INCIDENT_CLOSED",
                         "sourceIncidentId":"%1$s","occurredAt":"2026-04-28T00:00:50Z",
                         "closeReason":"FOUND_SAFE"}
                        """
                                .formatted(
                                        jdbcTemplate.queryForObject(
                                                "SELECT source_incident_id FROM incident WHERE id = ?",
                                                UUID.class,
                                                OTHER_INCIDENT_ID)));

        // then
        assertAccepted(closed, 202);
        assertOtherSearchEnded();
        assertSearchStarts();
    }

    private void assertOtherSearchEnded() {
        assertThat(statusOf("incident", OTHER_INCIDENT_ID)).isEqualTo("CLOSED");
        assertThat(statusOf("duty_shift", OTHER_DUTY_SHIFT_ID)).isEqualTo("ENDED");
        assertThat(statusOf("search_path", OTHER_PATH_ID)).isEqualTo("ENDED");
    }

    private void assertSearchStarts() throws Exception {
        assertAccepted(startDutyShift(), 201);
        assertAccepted(startSearchPath(), 201);
        assertAccepted(appendPoints(), 200);
    }

    private void assertAccepted(MockHttpServletResponse response, int status) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
    }

    private void assertWriteConflict(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(409);
        assertThat(response.getContentAsString()).isEqualTo("{\"error\":\"write_conflict\"}");
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private void insertActiveDutyShift() {
        jdbcTemplate.update(
                """
                INSERT INTO duty_shift
                    (id, operational_period_id, incident_assignment_id, status, started_by_account_id,
                     started_at, created_at, updated_at)
                VALUES (gen_random_uuid(), ?, '61000000-0000-0000-0000-000000002621', 'ACTIVE', ?,
                        '2026-04-28T00:00:00Z', now(), now())
                """,
                OP_ID,
                ACCOUNT_ID);
    }

    private String statusOf(String table, UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM " + table + " WHERE id = ?", String.class, id);
    }

    private MockHttpServletResponse endOtherDutyShift() throws Exception {
        return sendFromApp(
                patch("/api/duty-shifts/{id}", OTHER_DUTY_SHIFT_ID),
                "duty-end",
                """
                {"incidentId":"%s","opId":"%s","action":"END","clientTs":"2026-04-28T00:00:50Z"}
                """
                        .formatted(OTHER_INCIDENT_ID, OTHER_OP_ID));
    }

    private MockHttpServletResponse startDutyShift() throws Exception {
        return sendFromApp(
                post("/api/duty-shifts"),
                "duty-start",
                """
                {"incidentId":"%s","opId":"%s","clientTs":"2026-04-28T00:01:00Z"}
                """
                        .formatted(INCIDENT_ID, OP_ID));
    }

    private MockHttpServletResponse startSearchPath() throws Exception {
        return sendFromApp(
                post("/api/search-paths"),
                "path-start",
                """
                {"searchPathId":"%s","incidentId":"%s","opId":"%s",
                 "clientTs":"2026-04-28T00:01:00Z","clockOffsetMs":0}
                """
                        .formatted(PATH_ID, INCIDENT_ID, OP_ID));
    }

    private MockHttpServletResponse appendPoints() throws Exception {
        return sendFromApp(
                post("/api/search-paths/batch"),
                "path-batch",
                """
                {"pathId":"%s","incidentId":"%s","opId":"%s","clockOffsetMs":0,
                 "points":[
                  {"pointId":"p1","lon":126.913400,"lat":35.163100,"speedMps":1.0,
                   "horizontalAccuracyM":5,"clientTs":"2026-04-28T00:01:00Z","locationProvider":"gps"},
                  {"pointId":"p2","lon":126.913410,"lat":35.163110,"speedMps":1.0,
                   "horizontalAccuracyM":5,"clientTs":"2026-04-28T00:01:05Z","locationProvider":"gps"}]}
                """
                        .formatted(PATH_ID, INCIDENT_ID, OP_ID));
    }

    private MockHttpServletResponse sendFromApp(
            MockHttpServletRequestBuilder request, String idempotencyKey, String body)
            throws Exception {
        TestSecurityContextHolder.setAuthentication(
                new SuriMapAuthentication(
                        ACCOUNT_ID.toString(),
                        AccountType.PATROL_CAR,
                        OrganizationType.POLICE_SUBSTATION,
                        Channel.APP,
                        null,
                        List.of(new SimpleGrantedAuthority(Role.MEMBER.name()))));
        return send(request.header("X-Client-Channel", "APP"), idempotencyKey, body);
    }

    private MockHttpServletResponse send(
            MockHttpServletRequestBuilder request, String idempotencyKey, String body)
            throws Exception {
        return mockMvc.perform(
                        request.contentType(MediaType.APPLICATION_JSON)
                                .header("Idempotency-Key", idempotencyKey)
                                .content(body))
                .andReturn()
                .getResponse();
    }
}
