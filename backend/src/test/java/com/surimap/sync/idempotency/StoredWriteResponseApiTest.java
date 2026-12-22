package com.surimap.sync.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.surimap.client.storage.MockObjectStorageAdapter;
import com.surimap.common.auth.AccountType;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.OrganizationType;
import com.surimap.common.auth.Role;
import com.surimap.common.auth.SuriMapAuthentication;
import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@AutoConfigureMockMvc(addFilters = false)
@TestPropertySource(properties = "surimap.object-storage.provider=mock")
class StoredWriteResponseApiTest extends PostGisIntegrationTestSupport {

    private static final String INCIDENT_ID = "10000000-0000-0000-0000-000000006801";
    private static final String OP_ID = "70000000-0000-0000-0000-000000006801";
    private static final String ENDED_OP_ID = "70000000-0000-0000-0000-000000006802";
    private static final String NEXT_OP_ID = "70000000-0000-0000-0000-000000006803";
    private static final String OVERALL_AREA_ID = "72000000-0000-0000-0000-000000006801";
    // A와 B는 같은 사건에 배정되어 근무 중이고 업무폰 한 대를 번갈아 쓴다.
    private static final String ACCOUNT_A = "62000000-0000-0000-0000-000000006801";
    private static final String ACCOUNT_B = "62000000-0000-0000-0000-000000006802";
    private static final String COMMANDER_A = "63000000-0000-0000-0000-000000006801";
    private static final String COMMANDER_B = "63000000-0000-0000-0000-000000006802";
    private static final String POLICE_PHONE_ID = "50000000-0000-0000-0000-000000006801";
    private static final String DUTY_SHIFT_A = "60000000-0000-0000-0000-000000006801";
    private static final String DUTY_SHIFT_B = "60000000-0000-0000-0000-000000006802";
    private static final String MARKER_ID = "80000000-0000-0000-0000-000000006801";
    private static final String PHOTO_ID = "82000000-0000-0000-0000-000000006801";
    private static final String PHOTO_OBJECT_KEY = "markers/6801/photo.jpg";
    private static final String SEARCH_PATH_ID = "81000000-0000-0000-0000-000000006801";
    private static final Timestamp BASE_TS = Timestamp.from(Instant.parse("2026-12-02T00:00:00Z"));
    private static final List<String> RECORD_TABLES =
            List.of(
                    "incident",
                    "operational_period",
                    "duty_shift",
                    "handover_memo",
                    "marker",
                    "photo",
                    "search_path",
                    "search_path_gps_point",
                    "search_path_segment",
                    "search_path_lifecycle_event",
                    "search_area",
                    "event_dispatch_job",
                    "idempotency_record");

    @Autowired private MockMvc mockMvc;
    @Autowired private MockObjectStorageAdapter objectStorage;

    @BeforeEach
    void seedIncidentWithTwoAccountsOnDuty() {
        jdbcTemplate.execute(
                """
        TRUNCATE TABLE
          event_dispatch_job, idempotency_record, fcm_token, photo, marker, handover_memo,
          search_path_lifecycle_event, search_path_gps_point, search_path_excluded_point,
          search_path_segment, search_path, duty_shift, search_area_assignment, search_area,
          operational_period, incident_assignment, account, incident
        CASCADE
        """);
        objectStorage.clear();
        jdbcTemplate.update(
                """
        INSERT INTO incident (
          id, source_incident_id, title, status, opened_at, version, created_at, updated_at
        )
        VALUES (?::uuid, gen_random_uuid(), 'Stored response incident', 'OPEN', ?, 1, ?, ?)
        """,
                INCIDENT_ID,
                BASE_TS,
                BASE_TS,
                BASE_TS);
        insertAssignedAccount(ACCOUNT_A, "TEAM", "MISSING_TEAM", "MEMBER");
        insertAssignedAccount(ACCOUNT_B, "TEAM", "MISSING_TEAM", "MEMBER");
        insertAssignedAccount(COMMANDER_A, "COMMAND", "POLICE_SUBSTATION", "INCIDENT_COMMANDER");
        insertAssignedAccount(COMMANDER_B, "COMMAND", "POLICE_SUBSTATION", "MEMBER");
        insertOperationalPeriod(OP_ID, 1, "ACTIVE");
        jdbcTemplate.update(
                """
        INSERT INTO search_area (
          id, operational_period_id, parent_search_area_id, name, area_level, geometry, status,
          version, created_by_account_id, created_at, updated_at
        )
        VALUES (
          ?::uuid, ?::uuid, NULL, '전체 구역', 'OVERALL',
          ST_GeomFromText('POLYGON((126.904 35.158,126.923 35.158,126.923 35.173,126.904 35.173,126.904 35.158))', 4326),
          'ACTIVE', 1, ?::uuid, ?, ?
        )
        """,
                OVERALL_AREA_ID,
                OP_ID,
                COMMANDER_A,
                BASE_TS,
                BASE_TS);
        insertDutyShift(DUTY_SHIFT_A, ACCOUNT_A);
        insertDutyShift(DUTY_SHIFT_B, ACCOUNT_B);
        jdbcTemplate.update(
                """
        INSERT INTO marker (
          id, incident_id, operational_period_id, duty_shift_id, marker_type, location, memo,
          occurred_at, created_by_account_id, marker_source, status, version, created_at, updated_at
        )
        VALUES (
          ?::uuid, ?::uuid, ?::uuid, ?::uuid, 'CLUE',
          ST_SetSRID(ST_MakePoint(126.9134, 35.1631), 4326), 'A가 남긴 마커',
          ?, ?::uuid, 'APP', 'ACTIVE', 1, ?, ?
        )
        """,
                MARKER_ID,
                INCIDENT_ID,
                OP_ID,
                DUTY_SHIFT_A,
                BASE_TS,
                ACCOUNT_A,
                BASE_TS,
                BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO photo (
          id, marker_id, object_key, status, content_type, size_bytes, upload_url_expires_at,
          version, created_at, updated_at
        )
        VALUES (?::uuid, ?::uuid, ?, 'PENDING_UPLOAD', 'image/jpeg', 1024,
          NOW() + INTERVAL '10 minutes', 1, ?, ?)
        """,
                PHOTO_ID,
                MARKER_ID,
                PHOTO_OBJECT_KEY,
                BASE_TS,
                BASE_TS);
        objectStorage.simulateUpload(PHOTO_OBJECT_KEY, "image/jpeg", 1024);
        jdbcTemplate.update(
                """
        INSERT INTO search_path (
          id, duty_shift_id, account_id, status, started_at, version, created_at, updated_at
        )
        VALUES (?::uuid, ?::uuid, ?::uuid, 'RECORDING', ?, 1, ?, ?)
        """,
                SEARCH_PATH_ID,
                DUTY_SHIFT_A,
                ACCOUNT_A,
                BASE_TS,
                BASE_TS,
                BASE_TS);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("writes")
    @DisplayName("다른 사람이 자기 계정으로 같은 멱등키와 본문을 보내면 저장된 응답을 받지 못하고 거절된다")
    void another_account_with_same_key_and_body_is_rejected(Write write) throws Exception {
        // given: A가 먼저 보낸 요청의 응답이 저장됐다.
        prepare(write);
        MockHttpServletResponse first = perform(write, write.firstAccount());
        assertThat(first.getStatus()).as(first.getContentAsString()).isBetween(200, 299);
        List<String> recordsAfterFirst = records();

        // when: B가 자기 계정으로 같은 멱등키와 본문을 보낸다.
        MockHttpServletResponse byAnotherAccount = perform(write, write.otherAccount());

        // then: B는 거절되고 기록은 바뀌지 않는다.
        assertThat(byAnotherAccount.getContentAsString())
                .isEqualTo("{\"error\":\"idempotency_mismatch\"}");
        assertThat(byAnotherAccount.getStatus()).isEqualTo(409);
        assertThat(records()).isEqualTo(recordsAfterFirst);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("writes")
    @DisplayName("처음 요청한 사람이 같은 멱등키와 본문으로 다시 보내면 저장된 응답을 받고 기록은 바뀌지 않는다")
    void first_account_receives_stored_response_again(Write write) throws Exception {
        // given
        prepare(write);
        MockHttpServletResponse first = perform(write, write.firstAccount());
        assertThat(first.getStatus()).as(first.getContentAsString()).isBetween(200, 299);
        List<String> recordsAfterFirst = records();

        // when
        MockHttpServletResponse again = perform(write, write.firstAccount());

        // then
        assertStoredResponse(again, first);
        assertThat(records()).isEqualTo(recordsAfterFirst);
    }

    @ParameterizedTest(name = "{0}, {1}")
    @MethodSource("appWritesAndLaterChanges")
    @DisplayName("근무 종료, 수색 차수 변경, 사건 종료 뒤에도 처음 요청한 사람은 저장된 응답을 받는다")
    void first_account_receives_stored_response_after_later_change(Write write, LaterChange change)
            throws Exception {
        // given: A의 응답이 저장된 뒤 근무, 수색 차수, 사건 중 하나가 바뀐다.
        prepare(write);
        MockHttpServletResponse first = perform(write, write.firstAccount());
        assertThat(first.getStatus()).as(first.getContentAsString()).isBetween(200, 299);
        change.apply(this);
        List<String> recordsAfterChange = records();

        // when
        MockHttpServletResponse again = perform(write, write.firstAccount());

        // then
        assertStoredResponse(again, first);
        assertThat(records()).isEqualTo(recordsAfterChange);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("writesWithIncidentAccessCheckedFirst")
    @DisplayName("처음 요청한 사람이라도 사건 배정이 끝났으면 저장된 응답을 찾기 전에 거절된다")
    void incident_access_is_checked_before_stored_response(Write write) throws Exception {
        // given: A의 응답이 저장된 뒤 A의 사건 배정이 끝났다.
        prepare(write);
        MockHttpServletResponse first = perform(write, write.firstAccount());
        assertThat(first.getStatus()).as(first.getContentAsString()).isBetween(200, 299);
        jdbcTemplate.update(
                "UPDATE incident_assignment SET revoked_at = NOW() WHERE account_id::text = ?",
                write.firstAccount());
        List<String> recordsAfterRevoke = records();

        // when
        MockHttpServletResponse again = perform(write, write.firstAccount());

        // then
        assertThat(again.getContentAsString()).isEqualTo("{\"error\":\"team_not_assigned\"}");
        assertThat(again.getStatus()).isEqualTo(403);
        assertThat(records()).isEqualTo(recordsAfterRevoke);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("searchPathWrites")
    @DisplayName("재전송으로 저장된 응답을 받은 계정이라도 사건 배정이 회수되면 수색 경로 쓰기의 저장된 응답을 받지 못한다")
    void search_path_stored_response_is_rejected_after_assignment_revoked(
            Write write, int rejectedStatus) throws Exception {
        // given: A가 같은 요청을 다시 보내 저장된 응답을 받은 뒤 A의 사건 배정이 회수됐다.
        prepare(write);
        MockHttpServletResponse first = perform(write, write.firstAccount());
        assertThat(first.getStatus()).as(first.getContentAsString()).isBetween(200, 299);
        assertStoredResponse(perform(write, write.firstAccount()), first);
        jdbcTemplate.update(
                "UPDATE incident_assignment SET revoked_at = NOW() WHERE account_id::text = ?",
                write.firstAccount());
        List<String> recordsAfterRevoke = records();

        // when
        MockHttpServletResponse again = perform(write, write.firstAccount());

        // then
        assertThat(again.getContentAsString())
                .isEqualTo("{\"error\":\"police_phone_not_assigned\"}");
        assertThat(again.getStatus()).isEqualTo(rejectedStatus);
        assertThat(records()).isEqualTo(recordsAfterRevoke);
    }

    static Stream<Arguments> searchPathWrites() {
        return Stream.of(
                Arguments.of(searchPathStart(), 403),
                Arguments.of(searchPathStatusUpdate(), 403),
                Arguments.of(searchPathPointsAppend(), 409));
    }

    static Stream<Arguments> appWritesAndLaterChanges() {
        return appWrites()
                .flatMap(
                        write ->
                                Stream.of(LaterChange.values())
                                        .map(change -> Arguments.arguments(write, change)));
    }

    static Stream<Write> writesWithIncidentAccessCheckedFirst() {
        return Stream.concat(
                Stream.of(dutyShiftStart(), dutyShiftEnd(), handoverMemoCreate()), webWrites());
    }

    static Stream<Write> writes() {
        return Stream.concat(appWrites(), webWrites());
    }

    static Stream<Write> appWrites() {
        return Stream.of(
                app(
                        "마커 생성",
                        () -> post("/api/markers"),
                        """
            {"incidentId": "%s", "opId": "%s", "type": "CLUE",
             "location": {"type": "Point", "coordinates": [126.913400, 35.163100]},
             "memo": "현장 마커", "clientTs": "2026-12-02T09:05:00+09:00", "clockOffsetMs": 0}
            """
                                .formatted(INCIDENT_ID, OP_ID)),
                app(
                        "마커 수정",
                        () -> patch("/api/markers/{id}", MARKER_ID),
                        "{\"version\": 1, \"memo\": \"고친 메모\", \"type\": \"CLUE\"}"),
                app(
                        "마커 삭제",
                        () -> delete("/api/markers/{id}", MARKER_ID),
                        "{\"version\": 1, \"reason\": \"잘못 등록\"}"),
                app(
                        "마커 생성 전 사진 업로드 URL",
                        () -> post("/api/markers/photos/upload-url"),
                        """
            {"markerId": "%s", "incidentId": "%s", "opId": "%s",
             "contentType": "image/jpeg", "sizeBytes": 1024}
            """
                                .formatted(UUID.randomUUID(), INCIDENT_ID, OP_ID)),
                app(
                        "사진 업로드 URL",
                        () -> post("/api/markers/{id}/photos/upload-url", MARKER_ID),
                        "{\"contentType\": \"image/jpeg\", \"sizeBytes\": 1024}"),
                app(
                        "사진 첨부",
                        () ->
                                post(
                                        "/api/markers/{id}/photos/{photoId}/attach",
                                        MARKER_ID,
                                        PHOTO_ID),
                        """
            {"contentType": "image/jpeg", "sizeBytes": 1024, "width": 640, "height": 480}
            """),
                searchPathStart(),
                searchPathStatusUpdate(),
                searchPathPointsAppend(),
                dutyShiftStart(),
                dutyShiftEnd(),
                handoverMemoCreate());
    }

    static Stream<Write> webWrites() {
        return Stream.of(
                web(
                        "수색 차수 시작",
                        () -> post("/api/operational-periods"),
                        """
            {"incidentId": "%s", "reason": "RE_SEARCH", "clientTs": "2026-12-02T09:30:00+09:00"}
            """
                                .formatted(INCIDENT_ID)),
                web(
                        "수색 구역 생성",
                        () -> post("/api/search-areas"),
                        """
            {"incidentId": "%s", "opId": "%s", "areaLevel": "TEAM",
             "clientTs": "2026-12-02T09:30:00+09:00",
             "geometry": {"type": "Polygon", "coordinates": [[[126.905, 35.159], [126.910, 35.159],
               [126.910, 35.164], [126.905, 35.164], [126.905, 35.159]]]}}
            """
                                .formatted(INCIDENT_ID, OP_ID)),
                web(
                        "차수 비교 생성",
                        () -> post("/api/operational-periods/comparisons"),
                        """
            {"incidentId": "%s", "operationalPeriodIds": ["%s", "%s"]}
            """
                                .formatted(INCIDENT_ID, OP_ID, ENDED_OP_ID),
                        """
            INSERT INTO operational_period (
              id, incident_id, sequence_number, status, reason, started_by_account_id,
              started_at, ended_at, version, created_at, updated_at
            )
            VALUES ('%s', '%s', 2, 'ENDED', 'RE_SEARCH', '%s', NOW(), NOW(), 1, NOW(), NOW())
            """
                                .formatted(ENDED_OP_ID, INCIDENT_ID, COMMANDER_A)));
    }

    private void insertAssignedAccount(
            String accountId, String accountType, String organizationType, String incidentRole) {
        jdbcTemplate.update(
                """
        INSERT INTO account (
          id, login_id, password_hash, display_name, account_type, organization_type, status,
          created_at, updated_at
        )
        VALUES (?::uuid, ?, '{noop}fixture', ?, ?, ?, 'ACTIVE', ?, ?)
        """,
                accountId,
                "acct-" + accountId,
                "account " + accountId,
                accountType,
                organizationType,
                BASE_TS,
                BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO incident_assignment (
          id, incident_id, account_id, incident_role, assigned_at, created_at, updated_at
        )
        VALUES (gen_random_uuid(), ?::uuid, ?::uuid, ?, ?, ?, ?)
        """,
                INCIDENT_ID,
                accountId,
                incidentRole,
                BASE_TS,
                BASE_TS,
                BASE_TS);
    }

    private void insertOperationalPeriod(String opId, int sequenceNumber, String status) {
        jdbcTemplate.update(
                """
        INSERT INTO operational_period (
          id, incident_id, sequence_number, status, reason, started_by_account_id,
          started_at, version, created_at, updated_at
        )
        VALUES (?::uuid, ?::uuid, ?, ?, 'RE_SEARCH', ?::uuid, ?, 1, ?, ?)
        """,
                opId,
                INCIDENT_ID,
                sequenceNumber,
                status,
                COMMANDER_A,
                BASE_TS,
                BASE_TS,
                BASE_TS);
    }

    private void insertDutyShift(String dutyShiftId, String accountId) {
        jdbcTemplate.update(
                """
        INSERT INTO duty_shift (
          id, operational_period_id, incident_assignment_id, status,
          started_by_account_id, started_at, version, created_at, updated_at
        )
        SELECT ?::uuid, ?::uuid, id, 'ACTIVE', account_id, ?, 1, ?, ?
        FROM incident_assignment
        WHERE account_id = ?::uuid
        """,
                dutyShiftId,
                OP_ID,
                BASE_TS,
                BASE_TS,
                BASE_TS,
                accountId);
    }

    private void prepare(Write write) {
        write.givenSql().forEach(jdbcTemplate::update);
    }

    // 운영에서는 X-PolicePhone-Id 헤더 값이 인증 필터에서 인증 정보에 담긴다. 그래서 테스트에서도 같은 값을 넣었다.
    private MockHttpServletResponse perform(Write write, String accountId) throws Exception {
        boolean app = write.channel() == Channel.APP;
        TestSecurityContextHolder.setAuthentication(
                new SuriMapAuthentication(
                        accountId,
                        app ? AccountType.TEAM : AccountType.COMMAND,
                        app ? OrganizationType.MISSING_TEAM : OrganizationType.POLICE_SUBSTATION,
                        write.channel(),
                        app ? POLICE_PHONE_ID : null,
                        List.of(
                                new SimpleGrantedAuthority(
                                        app ? Role.MEMBER.name() : Role.FIELD_COMMANDER.name()))));
        MockHttpServletRequestBuilder request =
                write.request()
                        .get()
                        .header("Authorization", "Bearer token")
                        .header("X-Client-Channel", write.channel().name())
                        .header("Idempotency-Key", "idem-stored-response-68")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(write.body());
        if (app) {
            request.header("X-PolicePhone-Id", POLICE_PHONE_ID);
        }
        MockHttpServletResponse response = mockMvc.perform(request).andReturn().getResponse();
        response.setCharacterEncoding("UTF-8");
        return response;
    }

    private List<String> records() {
        return RECORD_TABLES.stream()
                .flatMap(
                        table ->
                                jdbcTemplate
                                        .queryForList(
                                                "SELECT '%s ' || to_jsonb(t)::text FROM %s t ORDER BY 1"
                                                        .formatted(table, table),
                                                String.class)
                                        .stream())
                .toList();
    }

    private static void assertStoredResponse(
            MockHttpServletResponse actual, MockHttpServletResponse stored) throws Exception {
        assertThat(actual.getContentAsString()).isEqualTo(stored.getContentAsString());
        assertThat(actual.getStatus()).isEqualTo(stored.getStatus());
    }

    private static Write searchPathStart() {
        return app(
                "수색 경로 시작",
                () -> post("/api/search-paths"),
                """
        {"searchPathId": "%s", "incidentId": "%s", "opId": "%s",
         "clientTs": "2026-12-02T00:10:00Z", "clockOffsetMs": 0}
        """
                        .formatted(UUID.randomUUID(), INCIDENT_ID, OP_ID),
                "UPDATE search_path SET status = 'ENDED', ended_at = NOW()");
    }

    private static Write searchPathStatusUpdate() {
        return app(
                "수색 경로 상태 변경",
                () -> patch("/api/search-paths/{id}", SEARCH_PATH_ID),
                "{\"action\": \"PAUSE\", \"clientTs\": \"2026-12-02T00:20:00Z\", \"clockOffsetMs\": 0}");
    }

    private static Write searchPathPointsAppend() {
        return app(
                "좌표 묶음 저장",
                () -> post("/api/search-paths/batch"),
                """
        {"incidentId": "%s", "opId": "%s", "pathId": "%s", "clockOffsetMs": 0, "points": [
          {"pointId": "p1", "lon": 126.9130, "lat": 35.1630, "speedMps": 1.2,
           "horizontalAccuracyM": 5, "clientTs": "2026-12-02T09:10:00+09:00",
           "locationProvider": "gps", "elapsedRealtimeNanos": 1000000000},
          {"pointId": "p2", "lon": 126.9131, "lat": 35.1630, "speedMps": 1.2,
           "horizontalAccuracyM": 5, "clientTs": "2026-12-02T09:10:08+09:00",
           "locationProvider": "gps", "elapsedRealtimeNanos": 9000000000}]}
        """
                        .formatted(INCIDENT_ID, OP_ID, SEARCH_PATH_ID));
    }

    private static Write dutyShiftStart() {
        return app(
                "근무 시작",
                () -> post("/api/duty-shifts"),
                """
        {"incidentId": "%s", "opId": "%s", "clientTs": "2026-12-02T09:00:00+09:00"}
        """
                        .formatted(INCIDENT_ID, OP_ID),
                "UPDATE duty_shift SET status = 'ENDED', ended_at = NOW(),"
                        + " ended_by_account_id = started_by_account_id");
    }

    private static Write dutyShiftEnd() {
        return app(
                "근무 종료",
                () -> patch("/api/duty-shifts/{id}", DUTY_SHIFT_A),
                """
        {"incidentId": "%s", "opId": "%s", "action": "END",
         "clientTs": "2026-12-02T09:40:00+09:00"}
        """
                        .formatted(INCIDENT_ID, OP_ID));
    }

    private static Write handoverMemoCreate() {
        return app(
                "인수인계 메모 작성",
                () -> post("/api/handover-memos"),
                """
        {"incidentId": "%s", "opId": "%s", "memoTargetType": "OPERATIONAL_PERIOD",
         "memoTargetId": "%s", "content": "인수인계", "clientTs": "2026-12-02T09:20:00+09:00"}
        """
                        .formatted(INCIDENT_ID, OP_ID, OP_ID));
    }

    private static Write app(
            String name,
            Supplier<MockHttpServletRequestBuilder> request,
            String body,
            String... givenSql) {
        return new Write(name, Channel.APP, request, body, List.of(givenSql));
    }

    private static Write web(
            String name,
            Supplier<MockHttpServletRequestBuilder> request,
            String body,
            String... givenSql) {
        return new Write(name, Channel.WEB, request, body, List.of(givenSql));
    }

    enum LaterChange {
        DUTY_SHIFT_ENDED("근무 종료 뒤") {
            @Override
            void apply(StoredWriteResponseApiTest test) {
                test.jdbcTemplate.update(
                        "UPDATE duty_shift SET status = 'ENDED', ended_at = NOW(),"
                                + " ended_by_account_id = started_by_account_id");
            }
        },
        OPERATIONAL_PERIOD_CHANGED("수색 차수 변경 뒤") {
            @Override
            void apply(StoredWriteResponseApiTest test) {
                test.jdbcTemplate.update(
                        "UPDATE operational_period SET status = 'ENDED', ended_at = NOW(), version = 2");
                test.insertOperationalPeriod(NEXT_OP_ID, 2, "ACTIVE");
            }
        },
        INCIDENT_CLOSED("사건 종료 뒤") {
            @Override
            void apply(StoredWriteResponseApiTest test) {
                test.jdbcTemplate.update(
                        "UPDATE incident SET status = 'CLOSED', closed_at = NOW(), version = 2,"
                                + " closed_by_account_id = ?::uuid",
                        COMMANDER_A);
            }
        };

        private final String description;

        LaterChange(String description) {
            this.description = description;
        }

        abstract void apply(StoredWriteResponseApiTest test);

        @Override
        public String toString() {
            return description;
        }
    }

    record Write(
            String name,
            Channel channel,
            Supplier<MockHttpServletRequestBuilder> request,
            String body,
            List<String> givenSql) {

        String firstAccount() {
            return channel == Channel.APP ? ACCOUNT_A : COMMANDER_A;
        }

        String otherAccount() {
            return channel == Channel.APP ? ACCOUNT_B : COMMANDER_B;
        }

        @Override
        public String toString() {
            return name;
        }
    }
}
