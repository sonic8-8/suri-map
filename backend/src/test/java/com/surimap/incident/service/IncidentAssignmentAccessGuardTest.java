package com.surimap.incident.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.surimap.common.auth.AccountType;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.OrganizationType;
import com.surimap.common.auth.Role;
import com.surimap.global.auth.RequireIncidentAccess;
import com.surimap.global.auth.SuriMapPrincipal;
import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@AutoConfigureMockMvc(addFilters = false)
@TestPropertySource(properties = "surimap.board.search-path.enabled=true")
@DisplayName("요청한 사건의 사건 권한과 다른 사건의 수색 차수 확인")
class IncidentAssignmentAccessGuardTest extends PostGisIntegrationTestSupport {

    private static final UUID ASSIGNED_INCIDENT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000008901");
    private static final UUID OTHER_INCIDENT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000008902");
    private static final UUID ASSIGNED_OP_ID =
            UUID.fromString("70000000-0000-0000-0000-000000008901");
    private static final UUID OTHER_OP_ID = UUID.fromString("70000000-0000-0000-0000-000000008902");
    private static final UUID ASSIGNED_AREA_ID =
            UUID.fromString("72000000-0000-0000-0000-000000008901");
    private static final UUID OTHER_AREA_ID =
            UUID.fromString("72000000-0000-0000-0000-000000008902");
    private static final UUID MEMBER_ID = UUID.fromString("62000000-0000-0000-0000-000000008901");
    private static final UUID COMMANDER_ID =
            UUID.fromString("62000000-0000-0000-0000-000000008902");
    private static final UUID OTHER_INCIDENT_ACCOUNT_ID =
            UUID.fromString("62000000-0000-0000-0000-000000008903");
    private static final String CLIENT_TS = "2026-12-23T00:10:00Z";
    private static final String POLYGON =
            """
            {"type":"Polygon","coordinates":[[[126.91,35.16],[126.918,35.16],[126.918,35.166],[126.91,35.166],[126.91,35.16]]]}
            """;

    @Autowired private MockMvc mockMvc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @BeforeEach
    void seedAssignedAndOtherIncident() {
        jdbcTemplate.execute(
                """
        TRUNCATE TABLE
          event_dispatch_job, idempotency_record, handover_memo, duty_shift,
          search_area_assignment, search_area, operational_period,
          incident_assignment, account, incident
        CASCADE
        """);
        insertAccount(MEMBER_ID, "acct-guard-member", "TEAM", "MISSING_TEAM");
        insertAccount(COMMANDER_ID, "acct-guard-commander", "COMMAND", "MISSING_TEAM");
        insertAccount(OTHER_INCIDENT_ACCOUNT_ID, "acct-guard-other", "TEAM", "SUPPORT_UNIT");
        insertIncident(ASSIGNED_INCIDENT_ID, ASSIGNED_OP_ID, ASSIGNED_AREA_ID);
        insertIncident(OTHER_INCIDENT_ID, OTHER_OP_ID, OTHER_AREA_ID);
        assign(ASSIGNED_INCIDENT_ID, MEMBER_ID);
        assign(ASSIGNED_INCIDENT_ID, COMMANDER_ID);
        assign(OTHER_INCIDENT_ID, OTHER_INCIDENT_ACCOUNT_ID);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("requestsToOtherIncident")
    @DisplayName("다른 사건에 활성 배정이 있어도 요청한 사건의 사건 권한이 없으면 거절된다")
    void request_to_incident_without_access_is_rejected(
            String name, Channel channel, MockHttpServletRequestBuilder request) throws Exception {
        perform(channel, request)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error", is("incident_access_denied")));

        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT status FROM incident WHERE id = ?",
                                String.class,
                                OTHER_INCIDENT_ID))
                .isEqualTo("OPEN");
    }

    @Test
    @DisplayName("@RequireIncidentAccess가 붙은 API는 모두 거절 테스트에 들어 있다")
    void every_guarded_api_is_in_rejection_cases() {
        List<String> guardedApis =
                handlerMapping.getHandlerMethods().entrySet().stream()
                        .filter(
                                entry ->
                                        entry.getValue()
                                                .hasMethodAnnotation(RequireIncidentAccess.class))
                        .map(
                                entry ->
                                        entry.getKey()
                                                        .getMethodsCondition()
                                                        .getMethods()
                                                        .iterator()
                                                        .next()
                                                + " "
                                                + entry.getKey()
                                                        .getPatternValues()
                                                        .iterator()
                                                        .next())
                        .toList();

        assertThat(requestsToOtherIncident().map(arguments -> (String) arguments.get()[0]))
                .containsExactlyInAnyOrderElementsOf(guardedApis);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("requestsToAssignedIncident")
    @DisplayName("요청한 사건의 사건 권한이 있으면 요청이 성공한다")
    void request_to_incident_with_access_succeeds(
            String name, Channel channel, MockHttpServletRequestBuilder request) throws Exception {
        perform(channel, request).andExpect(status().is2xxSuccessful());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("requestsWithMisleadingIncidentIdParameter")
    @DisplayName("권한이 있는 사건 ID를 쿼리에 덧붙여도 바꾸려는 사건의 사건 권한이 없으면 거절된다")
    void misleading_incident_id_parameter_does_not_bypass_guard(
            String name, MockHttpServletRequestBuilder request) throws Exception {
        perform(Channel.WEB, request.param("incidentId", ASSIGNED_INCIDENT_ID.toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error", is("incident_access_denied")));
    }

    @Test
    @DisplayName("없는 수색 구역을 고치려는 요청은 거절된다")
    void request_to_unknown_search_area_is_rejected() throws Exception {
        perform(Channel.WEB, patchArea(UUID.randomUUID()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error", is("incident_access_denied")));
    }

    @Test
    @DisplayName("전체 수색 구역을 다른 사건의 수색 차수로 분할하려 하면 거절되고 분할된 구역이 저장되지 않는다")
    void split_of_overall_area_with_operational_period_of_other_incident_is_rejected()
            throws Exception {
        perform(Channel.WEB, splitArea(ASSIGNED_AREA_ID, OTHER_OP_ID))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("write_conflict")));

        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT COUNT(*) FROM search_area WHERE parent_search_area_id = ?",
                                Integer.class,
                                ASSIGNED_AREA_ID))
                .isZero();
    }

    @Test
    @DisplayName("상황판을 다른 사건의 수색 차수까지 넣어 조회해도 요청한 사건의 수색 구역만 응답에 있다")
    void board_excludes_areas_of_other_incident_operational_period() throws Exception {
        UUID assignedUnitId = UUID.randomUUID();
        UUID otherUnitId = UUID.randomUUID();
        insertArea(assignedUnitId, ASSIGNED_OP_ID, ASSIGNED_AREA_ID, "UNIT");
        insertArea(otherUnitId, OTHER_OP_ID, OTHER_AREA_ID, "UNIT");

        String board =
                perform(
                                Channel.WEB,
                                get(incidentPath("/board"), ASSIGNED_INCIDENT_ID)
                                        .param(
                                                "opIds",
                                                ASSIGNED_OP_ID.toString(),
                                                OTHER_OP_ID.toString()))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertThat(board)
                .contains(assignedUnitId.toString())
                .doesNotContain(otherUnitId.toString());
    }

    static Stream<Arguments> requestsToOtherIncident() {
        UUID incident = OTHER_INCIDENT_ID;
        UUID op = OTHER_OP_ID;
        UUID area = OTHER_AREA_ID;
        return Stream.of(
                web("GET /api/incidents/{incidentId}/board", get(incidentPath("/board"), incident)),
                web(
                        "POST /api/incidents/{incidentId}/board/search-paths/segments/query",
                        json(
                                post(incidentPath("/board/search-paths/segments/query"), incident),
                                "{\"opIds\":[],\"paths\":[]}")),
                web(
                        "POST /api/incidents/{incidentId}/board/search-paths/changes/query",
                        json(
                                post(incidentPath("/board/search-paths/changes/query"), incident),
                                "{\"opIds\":[],\"paths\":[]}")),
                web(
                        "GET /api/incidents/{incidentId}/events",
                        get(incidentPath("/events"), incident).accept(MediaType.TEXT_EVENT_STREAM)),
                web("GET /api/incidents/{incidentId}", get(incidentPath(""), incident)),
                web(
                        "POST /api/incidents/{incidentId}/close",
                        json(
                                post(incidentPath("/close"), incident),
                                """
                                {"closeReason":"FOUND","confirmPersonalDataRemoval":true}
                                """)),
                web(
                        "GET /api/incidents/{incidentId}/operational-periods",
                        get(incidentPath("/operational-periods"), incident)),
                app(
                        "GET /api/incidents/{incidentId}/map-revisions",
                        get(incidentPath("/map-revisions"), incident)),
                app(
                        "GET /api/duty-shifts",
                        get("/api/duty-shifts").param("incidentId", incident.toString())),
                app(
                        "GET /api/handover-memos",
                        get("/api/handover-memos").param("incidentId", incident.toString())),
                app(
                        "GET /api/markers",
                        get("/api/markers").param("incidentId", incident.toString())),
                app(
                        "GET /api/search-areas",
                        get("/api/search-areas").param("incidentId", incident.toString())),
                app(
                        "GET /api/operational-periods/{operationalPeriodId}/handover-timeline",
                        get("/api/operational-periods/{id}/handover-timeline", op)
                                .param("incidentId", incident.toString())),
                app(
                        "GET /api/operational-periods/{operationalPeriodId}/search-history-summaries",
                        get("/api/operational-periods/{id}/search-history-summaries", op)
                                .param("incidentId", incident.toString())),
                app("POST /api/handover-memos", createMemo(incident, op)),
                app(
                        "POST /api/duty-shifts",
                        json(
                                post("/api/duty-shifts"),
                                "{\"incidentId\":\"%s\",\"opId\":\"%s\",\"clientTs\":\"%s\"}"
                                        .formatted(incident, op, CLIENT_TS))),
                app(
                        "PATCH /api/duty-shifts/{dutyShiftId}",
                        json(
                                patch("/api/duty-shifts/{id}", UUID.randomUUID()),
                                """
                                {"incidentId":"%s","opId":"%s","action":"END","clientTs":"%s"}
                                """
                                        .formatted(incident, op, CLIENT_TS))),
                web(
                        "POST /api/operational-periods",
                        json(
                                post("/api/operational-periods"),
                                "{\"incidentId\":\"%s\",\"reason\":\"RE_SEARCH\",\"clientTs\":\"%s\"}"
                                        .formatted(incident, CLIENT_TS))),
                web(
                        "POST /api/operational-periods/comparisons",
                        json(
                                post("/api/operational-periods/comparisons"),
                                "{\"incidentId\":\"%s\",\"operationalPeriodIds\":[\"%s\",\"%s\"]}"
                                        .formatted(incident, op, UUID.randomUUID()))),
                web("POST /api/search-areas", createArea(incident, op)),
                web("PATCH /api/search-areas/{searchAreaId}", patchArea(area)),
                web("POST /api/search-areas/{searchAreaId}/split", splitArea(area, op)),
                web(
                        "POST /api/search-areas/{searchAreaId}/assignments",
                        assignArea(area, incident, op)));
    }

    static Stream<Arguments> requestsToAssignedIncident() {
        return Stream.of(
                web("경로의 사건 ID", get(incidentPath("/operational-periods"), ASSIGNED_INCIDENT_ID)),
                app(
                        "쿼리의 사건 ID",
                        get("/api/duty-shifts")
                                .param("incidentId", ASSIGNED_INCIDENT_ID.toString())),
                app("본문의 사건 ID", createMemo(ASSIGNED_INCIDENT_ID, ASSIGNED_OP_ID)),
                web("수색 구역이 속한 사건", patchArea(ASSIGNED_AREA_ID)));
    }

    static Stream<Arguments> requestsWithMisleadingIncidentIdParameter() {
        return Stream.of(
                Arguments.of("본문의 사건 ID", createMemo(OTHER_INCIDENT_ID, OTHER_OP_ID)),
                Arguments.of("수색 구역 수정", patchArea(OTHER_AREA_ID)),
                Arguments.of(
                        "수색 구역 담당 배정",
                        assignArea(OTHER_AREA_ID, ASSIGNED_INCIDENT_ID, OTHER_OP_ID)));
    }

    private void insertAccount(
            UUID accountId, String loginId, String accountType, String organizationType) {
        jdbcTemplate.update(
                """
        INSERT INTO account (
          id, login_id, password_hash, display_name, account_type, organization_type, status,
          created_at, updated_at
        )
        VALUES (?, ?, '{noop}fixture', '가드 테스트 계정', ?, ?, 'ACTIVE', NOW(), NOW())
        """,
                accountId,
                loginId,
                accountType,
                organizationType);
    }

    private void insertIncident(UUID incidentId, UUID opId, UUID areaId) {
        Timestamp base = Timestamp.from(Instant.parse("2026-12-23T00:00:00Z"));
        jdbcTemplate.update(
                """
        INSERT INTO incident (
          id, source_incident_id, title, status, opened_at, version, created_at, updated_at
        )
        VALUES (?, gen_random_uuid(), 'Guard incident', 'OPEN', ?, 1, ?, ?)
        """,
                incidentId,
                base,
                base,
                base);
        jdbcTemplate.update(
                """
        INSERT INTO operational_period (
          id, incident_id, sequence_number, status, reason, started_by_account_id,
          started_at, version, created_at, updated_at
        )
        VALUES (?, ?, 1, 'ACTIVE', 'INITIAL_IMPORT', ?, ?, 1, ?, ?)
        """,
                opId,
                incidentId,
                COMMANDER_ID,
                base,
                base,
                base);
        insertArea(areaId, opId, null, "OVERALL");
    }

    private void insertArea(UUID areaId, UUID opId, UUID parentAreaId, String areaLevel) {
        jdbcTemplate.update(
                """
        INSERT INTO search_area (
          id, operational_period_id, parent_search_area_id, name, area_level, geometry, status,
          version, created_by_account_id, created_at, updated_at
        )
        VALUES (?, ?, ?, '가드 테스트 구역', ?,
          ST_GeomFromText('POLYGON((126.904 35.158,126.923 35.158,126.923 35.173,126.904 35.173,126.904 35.158))', 4326),
          'ACTIVE', 1, ?, NOW(), NOW())
        """,
                areaId,
                opId,
                parentAreaId,
                areaLevel,
                COMMANDER_ID);
    }

    private void assign(UUID incidentId, UUID accountId) {
        jdbcTemplate.update(
                """
        INSERT INTO incident_assignment (
          id, incident_id, account_id, incident_role, assigned_at, created_at, updated_at
        )
        VALUES (gen_random_uuid(), ?, ?, 'MEMBER', NOW(), NOW(), NOW())
        """,
                incidentId,
                accountId);
    }

    private ResultActions perform(Channel channel, MockHttpServletRequestBuilder request)
            throws Exception {
        TestSecurityContextHolder.setAuthentication(
                channel == Channel.WEB
                        ? authentication(
                                COMMANDER_ID,
                                AccountType.COMMAND,
                                channel,
                                Role.MISSING_TEAM_COMMANDER)
                        : authentication(MEMBER_ID, AccountType.TEAM, channel, Role.MEMBER));
        return mockMvc.perform(
                request.header("X-Client-Channel", channel.name())
                        .header("Idempotency-Key", "idem-" + UUID.randomUUID()));
    }

    private static SuriMapPrincipal authentication(
            UUID accountId, AccountType accountType, Channel channel, Role role) {
        return new SuriMapPrincipal(
                accountId.toString(),
                accountType,
                OrganizationType.MISSING_TEAM,
                channel,
                null,
                List.of(new SimpleGrantedAuthority(role.name())));
    }

    private static Arguments web(String name, MockHttpServletRequestBuilder request) {
        return Arguments.of(name, Channel.WEB, request);
    }

    private static Arguments app(String name, MockHttpServletRequestBuilder request) {
        return Arguments.of(name, Channel.APP, request);
    }

    private static String incidentPath(String suffix) {
        return "/api/incidents/{incidentId}" + suffix;
    }

    private static MockHttpServletRequestBuilder createMemo(UUID incidentId, UUID opId) {
        return json(
                post("/api/handover-memos"),
                """
                {
                  "incidentId": "%s", "opId": "%s", "memoTargetType": "OPERATIONAL_PERIOD",
                  "content": "인수인계 메모", "clientTs": "%s"
                }
                """
                        .formatted(incidentId, opId, CLIENT_TS));
    }

    private static MockHttpServletRequestBuilder createArea(UUID incidentId, UUID opId) {
        return json(
                post("/api/search-areas"),
                """
                {
                  "incidentId": "%s", "opId": "%s", "areaLevel": "UNIT", "geometry": %s,
                  "clientTs": "%s"
                }
                """
                        .formatted(incidentId, opId, POLYGON, CLIENT_TS));
    }

    private static MockHttpServletRequestBuilder patchArea(UUID searchAreaId) {
        return json(
                patch("/api/search-areas/{id}", searchAreaId),
                "{\"memo\":\"메모\",\"clientTs\":\"%s\"}".formatted(CLIENT_TS));
    }

    private static MockHttpServletRequestBuilder splitArea(UUID searchAreaId, UUID opId) {
        return json(
                post("/api/search-areas/{id}/split", searchAreaId),
                """
                {"opId": "%s", "children": [%s, %s], "expectedVersion": 1, "clientTs": "%s"}
                """
                        .formatted(opId, POLYGON, POLYGON, CLIENT_TS));
    }

    private static MockHttpServletRequestBuilder assignArea(
            UUID searchAreaId, UUID incidentId, UUID opId) {
        return json(
                post("/api/search-areas/{id}/assignments", searchAreaId),
                """
                {"incidentId": "%s", "opId": "%s", "assigneeAccountIds": ["%s"], "clientTs": "%s"}
                """
                        .formatted(incidentId, opId, MEMBER_ID, CLIENT_TS));
    }

    private static MockHttpServletRequestBuilder json(
            MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
