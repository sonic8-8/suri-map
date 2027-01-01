package com.surimap.api.controller.operationalperiod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.surimap.api.controller.operationalperiod.request.CreateOperationalPeriodRequest;
import com.surimap.api.service.operationalperiod.OperationalPeriodApiService;
import com.surimap.client.storage.MockObjectStorageAdapter;
import com.surimap.common.auth.AccountType;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.OrganizationType;
import com.surimap.common.auth.Role;
import com.surimap.global.auth.SuriMapPrincipal;
import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfigureMockMvc(addFilters = false)
@TestPropertySource(properties = "surimap.object-storage.provider=mock")
@DisplayName("수색 차수 전환과 이전 수색 차수의 현장 기록")
class OperationalPeriodTransitionApiTest extends PostGisIntegrationTestSupport {

    private static final UUID INCIDENT_ID = UUID.fromString("10000000-0000-0000-0000-000000007101");
    private static final UUID OP_ID = UUID.fromString("70000000-0000-0000-0000-000000007101");
    private static final UUID ACCOUNT_ID = UUID.fromString("62000000-0000-0000-0000-000000007101");
    private static final UUID OTHER_ACCOUNT_ID =
            UUID.fromString("62000000-0000-0000-0000-000000007102");
    private static final UUID COMMANDER_ID =
            UUID.fromString("63000000-0000-0000-0000-000000007101");
    private static final UUID ASSIGNMENT_ID =
            UUID.fromString("61000000-0000-0000-0000-000000007101");
    private static final UUID OTHER_ASSIGNMENT_ID =
            UUID.fromString("61000000-0000-0000-0000-000000007102");
    private static final UUID DUTY_SHIFT_ID =
            UUID.fromString("71000000-0000-0000-0000-000000007101");
    private static final UUID OTHER_DUTY_SHIFT_ID =
            UUID.fromString("71000000-0000-0000-0000-000000007102");
    private static final UUID SEARCH_PATH_ID =
            UUID.fromString("75000000-0000-0000-0000-000000007101");
    private static final UUID OTHER_SEARCH_PATH_ID =
            UUID.fromString("75000000-0000-0000-0000-000000007102");
    private static final UUID MARKER_ID = UUID.fromString("73000000-0000-0000-0000-000000007101");
    private static final UUID PHOTO_ID = UUID.fromString("74000000-0000-0000-0000-000000007101");
    private static final String PHOTO_OBJECT_KEY = "photo-7101.jpg";
    private static final Instant BASE_TS = Instant.parse("2026-12-02T00:00:00Z");

    @Autowired private MockMvc mockMvc;
    @Autowired private MockObjectStorageAdapter objectStorage;
    @Autowired private OperationalPeriodApiService operationalPeriodApiService;
    @Autowired private PlatformTransactionManager transactionManager;

    @BeforeEach
    void seedRecordingAccounts() {
        jdbcTemplate.execute(
                """
        TRUNCATE TABLE
          event_dispatch_job, idempotency_record, fcm_token, photo, marker,
          handover_memo, search_path_lifecycle_event, search_path_segment, search_path,
          duty_shift, search_area_assignment, search_area, operational_period,
          incident_assignment, account, incident
        CASCADE
        """);
        Timestamp base = Timestamp.from(BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO incident (
          id, source_incident_id, title, status, opened_at, version, created_at, updated_at
        )
        VALUES (?, gen_random_uuid(), 'Operational period transition incident', 'OPEN', ?, 1, ?, ?)
        """,
                INCIDENT_ID,
                base,
                base,
                base);
        jdbcTemplate.update(
                """
        INSERT INTO account (
          id, login_id, password_hash, display_name, account_type, organization_type, status,
          created_at, updated_at
        )
        VALUES
          (?, 'acct-op-transition-1', '{noop}fixture', '현장1팀', 'TEAM', 'MISSING_TEAM',
           'ACTIVE', ?, ?),
          (?, 'acct-op-transition-2', '{noop}fixture', '현장2팀', 'TEAM', 'MISSING_TEAM',
           'ACTIVE', ?, ?),
          (?, 'acct-op-transition-command', '{noop}fixture', '지휘 계정', 'COMMAND',
           'POLICE_SUBSTATION', 'ACTIVE', ?, ?)
        """,
                ACCOUNT_ID,
                base,
                base,
                OTHER_ACCOUNT_ID,
                base,
                base,
                COMMANDER_ID,
                base,
                base);
        insertAssignment(ASSIGNMENT_ID, ACCOUNT_ID);
        insertAssignment(OTHER_ASSIGNMENT_ID, OTHER_ACCOUNT_ID);
        jdbcTemplate.update(
                """
        INSERT INTO operational_period (
          id, incident_id, sequence_number, status, reason, started_by_account_id,
          started_at, version, created_at, updated_at
        )
        VALUES (?, ?, 1, 'ACTIVE', 'INITIAL_IMPORT', ?, ?, 1, ?, ?)
        """,
                OP_ID,
                INCIDENT_ID,
                COMMANDER_ID,
                base,
                base,
                base);
        // 현장1팀은 수색 경로를 기록하고 있고, 현장2팀은 수색 경로를 일시정지했다.
        insertActiveDutyShift(DUTY_SHIFT_ID, ASSIGNMENT_ID, ACCOUNT_ID);
        insertActiveDutyShift(OTHER_DUTY_SHIFT_ID, OTHER_ASSIGNMENT_ID, OTHER_ACCOUNT_ID);
        insertSearchPath(SEARCH_PATH_ID, DUTY_SHIFT_ID, ACCOUNT_ID, "RECORDING");
        insertSearchPath(OTHER_SEARCH_PATH_ID, OTHER_DUTY_SHIFT_ID, OTHER_ACCOUNT_ID, "PAUSED");
        jdbcTemplate.update(
                """
        INSERT INTO marker (
          id, incident_id, operational_period_id, duty_shift_id, marker_type, location,
          occurred_at, created_by_account_id, marker_source, status, version, created_at, updated_at
        )
        VALUES (?, ?, ?, ?, 'CLUE', ST_SetSRID(ST_MakePoint(126.913400, 35.163100), 4326),
          ?, ?, 'APP', 'ACTIVE', 1, ?, ?)
        """,
                MARKER_ID,
                INCIDENT_ID,
                OP_ID,
                DUTY_SHIFT_ID,
                base,
                ACCOUNT_ID,
                base,
                base);
        jdbcTemplate.update(
                """
        INSERT INTO photo (
          id, marker_id, object_key, status, content_type, size_bytes, upload_url_expires_at,
          version, created_at, updated_at
        )
        VALUES (?, ?, ?, 'PENDING_UPLOAD', 'image/jpeg', 1024, NOW() + INTERVAL '15 minutes',
          1, ?, ?)
        """,
                PHOTO_ID,
                MARKER_ID,
                PHOTO_OBJECT_KEY,
                base,
                base);
        objectStorage.clear();
        objectStorage.simulateUpload(PHOTO_OBJECT_KEY, "image/jpeg", 1024);
    }

    @Test
    @DisplayName("새 수색 차수를 열면 이전 수색 차수의 모든 계정 근무와 끝나지 않은 수색 경로가 끝난다")
    void open_next_op_ends_previous_duty_shifts_and_unfinished_search_paths() {
        // when: 지휘 계정이 새 수색 차수를 연다. 업무폰에서는 아무 요청도 오지 않는다.
        openNextOp();

        // then: 두 계정의 근무와 수색 경로가 새 수색 차수를 연 시각에 끝난다.
        assertThat(
                        jdbcTemplate.queryForObject(
                                """
                SELECT count(*)
                FROM duty_shift ds JOIN operational_period op ON op.id = ds.operational_period_id
                WHERE op.id = ? AND ds.status = 'ENDED' AND ds.ended_at = op.ended_at
                """,
                                Integer.class,
                                OP_ID))
                .isEqualTo(2);
        assertThat(
                        jdbcTemplate.queryForObject(
                                """
                SELECT count(*)
                FROM search_path sp
                JOIN duty_shift ds ON ds.id = sp.duty_shift_id
                JOIN operational_period op ON op.id = ds.operational_period_id
                WHERE op.id = ? AND sp.status = 'ENDED' AND sp.ended_at = op.ended_at
                """,
                                Integer.class,
                                OP_ID))
                .isEqualTo(2);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("previousOpWrites")
    @DisplayName("수색 차수가 바뀐 줄 모르고 남긴 현장 기록은 이전 수색 차수의 기록으로 처리되고 근무와 수색 경로는 끝난 상태로 남는다")
    void previous_op_write_after_transition_succeeds_and_keeps_records_ended(
            String name, MockHttpServletRequestBuilder request) throws Exception {
        // given: 업무폰이 모르는 사이에 새 수색 차수가 열렸다.
        openNextOp();

        // when & then: 이전 수색 차수로 남긴 기록이 도착해도 성공한다.
        perform(request).andExpect(status().is2xxSuccessful());

        assertPreviousOpRecordsEnded();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("racingWrites")
    @DisplayName("새 수색 차수를 여는 중에 들어온 근무 시작과 수색 경로 시작은 이전 수색 차수에 진행 중으로 남지 않는다")
    void write_racing_with_transition_does_not_stay_active_in_previous_op(
            String name, UUID accountId, MockHttpServletRequestBuilder request) throws Exception {
        // given: 현장2팀은 이전 수색 차수에 근무가 없다.
        jdbcTemplate.update("DELETE FROM search_path WHERE duty_shift_id = ?", OTHER_DUTY_SHIFT_ID);
        jdbcTemplate.update("DELETE FROM duty_shift WHERE id = ?", OTHER_DUTY_SHIFT_ID);
        CountDownLatch transitionWritten = new CountDownLatch(1);
        CountDownLatch commitAllowed = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            // when: 새 수색 차수를 여는 트랜잭션이 커밋되기 전에 업무폰의 쓰기가 들어온다.
            Future<?> transition =
                    executor.submit(
                            () ->
                                    new TransactionTemplate(transactionManager)
                                            .executeWithoutResult(
                                                    status -> {
                                                        openNextOp();
                                                        transitionWritten.countDown();
                                                        awaitUninterruptibly(commitAllowed);
                                                    }));
            assertThat(transitionWritten.await(10, TimeUnit.SECONDS)).isTrue();
            Future<ResultActions> write =
                    executor.submit(() -> perform(request, accountId, Channel.APP));
            try {
                write.get(2, TimeUnit.SECONDS);
            } catch (TimeoutException waitingForTransitionCommit) {
                // 쓰기 요청이 수색 차수 전환의 커밋을 기다리는 중이다.
            }
            commitAllowed.countDown();
            transition.get(10, TimeUnit.SECONDS);
            write.get(10, TimeUnit.SECONDS).andExpect(status().is2xxSuccessful());
        } finally {
            executor.shutdownNow();
        }

        // then: 쓰기는 수색 차수 전환이 끝난 뒤에 처리되어 이전 수색 차수의 끝난 기록으로 남는다.
        assertPreviousOpRecordsEnded();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"PAUSE,PAUSED", "RESUME,RESUMED", "END,ENDED"})
    @DisplayName("이전 수색 차수의 수색 경로 상태 변경이 늦게 도착하면 수색 경로는 그대로 두고 수색 경로 이력에만 남긴다")
    void late_search_path_action_is_kept_in_lifecycle_history(String action, String eventType)
            throws Exception {
        // given: 새 수색 차수가 열려 수색 경로가 이미 끝났다.
        openNextOp();
        Timestamp firstEndedAt = searchPathEndedAt();

        // when: 현장 경찰관이 이전 수색 차수의 수색 경로에 보낸 상태 변경이 늦게 도착한다.
        perform(searchPathStatus(action))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ENDED")));

        // then: 수색 경로는 처음 끝난 시각 그대로 끝난 상태로 남는다. 요청한 행동과 측정 시각은 이력에 남는다.
        assertThat(searchPathEndedAt()).isEqualTo(firstEndedAt);
        assertThat(lateLifecycleEventCount(eventType)).isEqualTo(1);
    }

    @Test
    @DisplayName("이전 수색 차수의 수색 경로에 같은 행동이 다른 요청으로 두 번 늦게 도착하면 이력도 두 건 남는다")
    void late_search_path_actions_from_different_requests_are_kept_separately() throws Exception {
        // given: 새 수색 차수가 열려 수색 경로가 이미 끝났다.
        openNextOp();

        // when: 현장 경찰관이 일시정지를 두 번 보냈다. 두 요청은 모두 늦게 도착한다.
        perform(searchPathStatus("PAUSE")).andExpect(status().isOk());
        perform(searchPathStatus("PAUSE")).andExpect(status().isOk());

        // then: 두 요청이 각각 이력으로 남는다.
        assertThat(lateLifecycleEventCount("PAUSED")).isEqualTo(2);
    }

    @Test
    @DisplayName("이전 수색 차수의 수색 경로 상태 변경을 같은 Idempotency-Key로 다시 보내도 이력은 한 건만 남는다")
    void replayed_late_search_path_action_is_kept_once() throws Exception {
        // given: 새 수색 차수가 열려 수색 경로가 이미 끝났다.
        openNextOp();
        String idempotencyKey = "idem-late-pause-" + UUID.randomUUID();

        // when: 일시정지 요청의 응답이 오지 않아 같은 요청이 같은 Idempotency-Key로 다시 전송된다.
        perform(searchPathStatus("PAUSE"), ACCOUNT_ID, Channel.APP, idempotencyKey)
                .andExpect(status().isOk());
        perform(searchPathStatus("PAUSE"), ACCOUNT_ID, Channel.APP, idempotencyKey)
                .andExpect(status().isOk());

        // then: 이력은 한 건만 남는다.
        assertThat(lateLifecycleEventCount("PAUSED")).isEqualTo(1);
    }

    @Test
    @DisplayName("웹에서 이전 수색 차수로 보낸 인수인계 메모는 지금처럼 op_mismatch로 거절된다")
    void web_handover_memo_for_previous_op_is_rejected() throws Exception {
        // given: 웹 화면을 보는 지휘관이 모르는 사이에 새 수색 차수가 열렸다.
        openNextOp();

        // when & then: 웹에서 이전 수색 차수로 인수인계 메모를 보낸다.
        perform(handoverMemoCreate(OP_ID), ACCOUNT_ID, Channel.WEB)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("op_mismatch")));
    }

    @Test
    @DisplayName("이전 수색 차수의 근무가 없던 계정의 근무 시작이 늦게 도착하면 이전 수색 차수가 끝난 시각의 근무로 남는다")
    void late_duty_shift_start_is_stored_within_previous_op() throws Exception {
        // given: 현장2팀은 이전 수색 차수에 근무가 없고, 그 사이에 새 수색 차수가 열렸다.
        jdbcTemplate.update("DELETE FROM search_path WHERE duty_shift_id = ?", OTHER_DUTY_SHIFT_ID);
        jdbcTemplate.update("DELETE FROM duty_shift WHERE id = ?", OTHER_DUTY_SHIFT_ID);
        openNextOp();

        // when: 현장2팀이 이전 수색 차수로 보낸 근무 시작이 늦게 도착한다.
        perform(dutyShiftStart(OP_ID), OTHER_ACCOUNT_ID, Channel.APP)
                .andExpect(status().isCreated());

        // then: 근무는 이전 수색 차수가 끝난 시각에 시작하고 끝난 것으로 남는다.
        assertThat(
                        jdbcTemplate.queryForObject(
                                """
                SELECT count(*)
                FROM duty_shift ds
                JOIN operational_period op ON op.id = ds.operational_period_id
                JOIN incident_assignment ia ON ia.id = ds.incident_assignment_id
                WHERE op.id = ? AND ia.account_id = ? AND ds.status = 'ENDED'
                  AND ds.started_at = op.ended_at AND ds.ended_at = op.ended_at
                """,
                                Integer.class,
                                OP_ID,
                                OTHER_ACCOUNT_ID))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("이전 수색 차수의 근무 종료가 늦게 도착해도 성공하고 근무가 처음 끝난 시각은 그대로다")
    void late_duty_shift_end_keeps_first_ended_at() throws Exception {
        // given: 새 수색 차수가 열려 근무가 이미 끝났다.
        openNextOp();
        Timestamp firstEndedAt = dutyShiftEndedAt();

        // when & then: 업무폰이 보낸 근무 종료가 늦게 도착한다.
        perform(dutyShiftEnd(OP_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ENDED")));

        assertThat(dutyShiftEndedAt()).isEqualTo(firstEndedAt);
    }

    @Test
    @DisplayName("새 수색 차수를 여는 중에 들어온 근무 종료 요청에는 서버에서 근무를 끝낸 시각이 응답된다. 이 요청으로 수색 이력 요약은 예약되지 않는다")
    void duty_shift_end_racing_with_transition_responds_with_server_ended_at() throws Exception {
        CountDownLatch transitionWritten = new CountDownLatch(1);
        CountDownLatch commitAllowed = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        String endedAt;
        try {
            // when: 근무 종료 요청에서 진행 중인 근무가 읽힌 뒤에 새 수색 차수를 여는 트랜잭션이 커밋된다.
            Future<?> transition =
                    executor.submit(
                            () ->
                                    new TransactionTemplate(transactionManager)
                                            .executeWithoutResult(
                                                    status -> {
                                                        openNextOp();
                                                        transitionWritten.countDown();
                                                        awaitUninterruptibly(commitAllowed);
                                                    }));
            assertThat(transitionWritten.await(10, TimeUnit.SECONDS)).isTrue();
            Future<ResultActions> end = executor.submit(() -> perform(dutyShiftEnd(OP_ID)));
            try {
                end.get(2, TimeUnit.SECONDS);
            } catch (TimeoutException waitingForTransitionCommit) {
                // 근무 종료 요청은 수색 차수 전환이 커밋된 뒤에 처리된다.
            }
            commitAllowed.countDown();
            transition.get(10, TimeUnit.SECONDS);
            endedAt =
                    JsonPath.read(
                            end.get(10, TimeUnit.SECONDS)
                                    .andExpect(status().isOk())
                                    .andReturn()
                                    .getResponse()
                                    .getContentAsString(),
                            "$.endedAt");
        } finally {
            executor.shutdownNow();
        }

        // then: 응답의 종료 시각은 새 수색 차수를 열 때 근무가 끝난 시각이다.
        // 이 근무로는 수색 이력 요약이 예약되지 않는다.
        assertThat(Instant.parse(endedAt)).isEqualTo(dutyShiftEndedAt().toInstant());
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT count(*) FROM search_history_summary WHERE duty_shift_id = ?",
                                Integer.class,
                                DUTY_SHIFT_ID))
                .isZero();
    }

    @Test
    @DisplayName("이전 수색 차수의 수색 경로로 늦게 도착한 GPS는 그 수색 경로에 저장된다")
    void late_gps_batch_is_stored_in_previous_op_search_path() throws Exception {
        // given: 새 수색 차수가 열려 수색 경로가 끝났다.
        openNextOp();

        // when: 화면을 끈 동안 모은 GPS가 늦게 도착한다.
        perform(searchPathBatch(SEARCH_PATH_ID)).andExpect(status().isOk());

        // then: GPS가 이전 수색 차수의 수색 경로에 쌓인다.
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT count(*) FROM search_path_gps_point WHERE search_path_id = ?",
                                Integer.class,
                                SEARCH_PATH_ID))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("이전 수색 차수로 시작한 수색 경로가 늦게 도착하면 이전 수색 차수의 끝난 수색 경로로 저장된다")
    void late_search_path_start_is_stored_as_ended_previous_op_path() throws Exception {
        // given: 새 수색 차수가 열렸다.
        openNextOp();
        UUID lateSearchPathId = UUID.fromString("75000000-0000-0000-0000-000000007103");

        // when: 업무폰이 이전 수색 차수로 시작한 수색 경로가 늦게 도착한다.
        perform(searchPathStart(lateSearchPathId, OP_ID)).andExpect(status().isCreated());

        // then: 수색 경로는 이전 수색 차수의 근무에 속하고 끝난 상태다.
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT duty_shift_id::text || ' ' || status FROM search_path WHERE id = ?",
                                String.class,
                                lateSearchPathId))
                .isEqualTo(DUTY_SHIFT_ID + " ENDED");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("closedIncidentWrites")
    @DisplayName("기록 시각이 사건 종료 시각보다 뒤인 이전 수색 차수의 기록은 incident_closed로 거절된다")
    void previous_op_write_after_incident_closed_is_rejected(
            String name, MockHttpServletRequestBuilder request) throws Exception {
        // given
        openNextOp();
        jdbcTemplate.update(
                "UPDATE incident SET status = 'CLOSED', closed_at = '2026-12-02T00:10:00Z' WHERE id = ?",
                INCIDENT_ID);

        // when & then
        perform(request).andExpect(jsonPath("$.error", is("incident_closed")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("revokedAssignmentSearchPathWrites")
    @DisplayName("사건 배정이 해제된 뒤 도착한 이전 수색 차수의 수색 경로 기록은 지금처럼 police_phone_not_assigned로 거절된다")
    void previous_op_search_path_write_after_assignment_revoked_is_rejected(
            String name, MockHttpServletRequestBuilder request) throws Exception {
        // given: 새 수색 차수가 열린 뒤 현장1팀의 사건 배정이 해제됐다.
        openNextOp();
        jdbcTemplate.update(
                "UPDATE incident_assignment SET revoked_at = NOW() WHERE id = ?", ASSIGNMENT_ID);

        perform(request).andExpect(jsonPath("$.error", is("police_phone_not_assigned")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("otherIncidentOpWrites")
    @DisplayName("사건에 없는 수색 차수로 보낸 기록은 거절된다")
    void write_for_op_outside_incident_is_rejected(
            String name, MockHttpServletRequestBuilder request, String error) throws Exception {
        perform(request).andExpect(status().isConflict()).andExpect(jsonPath("$.error", is(error)));
    }

    static Stream<Arguments> previousOpWrites() {
        return Stream.of(
                Arguments.of("마커 생성", markerCreate(OP_ID)),
                Arguments.of("마커의 사진 업로드 URL", markerPhotoUploadUrl()),
                Arguments.of("마커 생성 전 사진 업로드 URL", photoUploadUrl()),
                Arguments.of("사진 첨부", photoAttach()),
                Arguments.of("수색 경로 시작", searchPathStart(UUID.randomUUID(), OP_ID)),
                Arguments.of("수색 경로 일시정지", searchPathStatus("PAUSE")),
                Arguments.of("수색 경로 재개", searchPathStatus("RESUME")),
                Arguments.of("수색 경로 종료", searchPathStatus("END")),
                Arguments.of("좌표 묶음 저장", searchPathBatch(SEARCH_PATH_ID)),
                Arguments.of("새 수색 경로의 좌표 묶음 저장", searchPathBatch(UUID.randomUUID())),
                Arguments.of("근무 시작", dutyShiftStart(OP_ID)),
                Arguments.of("근무 종료", dutyShiftEnd(OP_ID)),
                Arguments.of("인수인계 메모 작성", handoverMemoCreate(OP_ID)));
    }

    static Stream<Arguments> racingWrites() {
        return Stream.of(
                Arguments.of("근무 시작", OTHER_ACCOUNT_ID, dutyShiftStart(OP_ID)),
                Arguments.of("수색 경로 시작", ACCOUNT_ID, searchPathStart(UUID.randomUUID(), OP_ID)),
                Arguments.of("새 수색 경로의 좌표 묶음 저장", ACCOUNT_ID, searchPathBatch(UUID.randomUUID())));
    }

    static Stream<Arguments> closedIncidentWrites() {
        return Stream.of(
                Arguments.of("마커 생성", markerCreate(OP_ID)),
                Arguments.of("근무 종료", dutyShiftEnd(OP_ID)),
                Arguments.of("인수인계 메모 작성", handoverMemoCreate(OP_ID)),
                Arguments.of("수색 경로 시작", searchPathStart(UUID.randomUUID(), OP_ID)),
                Arguments.of("좌표 묶음 저장", searchPathBatch(SEARCH_PATH_ID)),
                Arguments.of("새 수색 경로의 좌표 묶음 저장", searchPathBatch(UUID.randomUUID())),
                Arguments.of("수색 경로 일시정지", searchPathStatus("PAUSE")),
                Arguments.of("수색 경로 재개", searchPathStatus("RESUME")),
                Arguments.of("수색 경로 종료", searchPathStatus("END")));
    }

    static Stream<Arguments> revokedAssignmentSearchPathWrites() {
        return Stream.of(
                Arguments.of("수색 경로 시작", searchPathStart(UUID.randomUUID(), OP_ID)),
                Arguments.of("좌표 묶음 저장", searchPathBatch(SEARCH_PATH_ID)),
                Arguments.of("새 수색 경로의 좌표 묶음 저장", searchPathBatch(UUID.randomUUID())),
                Arguments.of("수색 경로 일시정지", searchPathStatus("PAUSE")),
                Arguments.of("수색 경로 재개", searchPathStatus("RESUME")),
                Arguments.of("수색 경로 종료", searchPathStatus("END")));
    }

    static Stream<Arguments> otherIncidentOpWrites() {
        UUID otherIncidentOpId = UUID.fromString("70000000-0000-0000-0000-000000007199");
        return Stream.of(
                Arguments.of("마커 생성", markerCreate(otherIncidentOpId), "op_mismatch"),
                Arguments.of("근무 시작", dutyShiftStart(otherIncidentOpId), "op_mismatch"),
                Arguments.of(
                        "수색 경로 시작",
                        searchPathStart(UUID.randomUUID(), otherIncidentOpId),
                        "op_mismatch"),
                Arguments.of("인수인계 메모 작성", handoverMemoCreate(otherIncidentOpId), "op_mismatch"),
                // 근무 종료는 근무의 수색 차수와 요청의 수색 차수가 다르면 먼저 거절된다.
                Arguments.of("근무 종료", dutyShiftEnd(otherIncidentOpId), "write_conflict"));
    }

    private void openNextOp() {
        operationalPeriodApiService.create(
                new CreateOperationalPeriodRequest(
                        INCIDENT_ID,
                        "RE_SEARCH",
                        null,
                        null,
                        OffsetDateTime.parse("2026-12-02T10:00:00+09:00")),
                "idem-op-transition-" + UUID.randomUUID(),
                COMMANDER_ID);
    }

    private void assertPreviousOpRecordsEnded() {
        assertThat(
                        jdbcTemplate.queryForList(
                                "SELECT DISTINCT status FROM duty_shift WHERE operational_period_id = ?",
                                String.class,
                                OP_ID))
                .containsOnly("ENDED");
        assertThat(
                        jdbcTemplate.queryForList(
                                """
                SELECT DISTINCT sp.status
                FROM search_path sp JOIN duty_shift ds ON ds.id = sp.duty_shift_id
                WHERE ds.operational_period_id = ?
                """,
                                String.class,
                                OP_ID))
                .containsOnly("ENDED");
    }

    private static void awaitUninterruptibly(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private Timestamp dutyShiftEndedAt() {
        return jdbcTemplate.queryForObject(
                "SELECT ended_at FROM duty_shift WHERE id = ?", Timestamp.class, DUTY_SHIFT_ID);
    }

    private Timestamp searchPathEndedAt() {
        return jdbcTemplate.queryForObject(
                "SELECT ended_at FROM search_path WHERE id = ?", Timestamp.class, SEARCH_PATH_ID);
    }

    private int lateLifecycleEventCount(String eventType) {
        return jdbcTemplate.queryForObject(
                """
        SELECT count(*)
        FROM search_path_lifecycle_event
        WHERE search_path_id = ? AND event_type = ? AND client_ts = ?
        """,
                Integer.class,
                SEARCH_PATH_ID,
                eventType,
                Timestamp.from(Instant.parse("2026-12-02T00:55:00Z")));
    }

    private void insertAssignment(UUID assignmentId, UUID accountId) {
        Timestamp base = Timestamp.from(BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO incident_assignment (
          id, incident_id, account_id, incident_role, assigned_at, created_at, updated_at
        )
        VALUES (?, ?, ?, 'MEMBER', ?, ?, ?)
        """,
                assignmentId,
                INCIDENT_ID,
                accountId,
                base,
                base,
                base);
    }

    private void insertActiveDutyShift(UUID dutyShiftId, UUID assignmentId, UUID accountId) {
        Timestamp base = Timestamp.from(BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO duty_shift (
          id, operational_period_id, incident_assignment_id, status,
          started_by_account_id, started_at, version, created_at, updated_at
        )
        VALUES (?, ?, ?, 'ACTIVE', ?, ?, 1, ?, ?)
        """,
                dutyShiftId,
                OP_ID,
                assignmentId,
                accountId,
                base,
                base,
                base);
    }

    private void insertSearchPath(
            UUID searchPathId, UUID dutyShiftId, UUID accountId, String status) {
        Timestamp base = Timestamp.from(BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO search_path (
          id, duty_shift_id, account_id, status, started_at, version, created_at, updated_at
        )
        VALUES (?, ?, ?, ?, ?, 1, ?, ?)
        """,
                searchPathId,
                dutyShiftId,
                accountId,
                status,
                base,
                base,
                base);
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return perform(request, ACCOUNT_ID, Channel.APP);
    }

    private ResultActions perform(
            MockHttpServletRequestBuilder request, UUID accountId, Channel channel)
            throws Exception {
        return perform(request, accountId, channel, "idem-" + UUID.randomUUID());
    }

    private ResultActions perform(
            MockHttpServletRequestBuilder request,
            UUID accountId,
            Channel channel,
            String idempotencyKey)
            throws Exception {
        request.header("X-Client-Channel", channel.name())
                .header("Authorization", "Bearer app-token")
                .header("Idempotency-Key", idempotencyKey);
        TestSecurityContextHolder.setAuthentication(
                new SuriMapPrincipal(
                        accountId.toString(),
                        AccountType.TEAM,
                        OrganizationType.MISSING_TEAM,
                        channel,
                        null,
                        List.of(new SimpleGrantedAuthority(Role.MEMBER.name()))));
        return mockMvc.perform(request);
    }

    private static MockHttpServletRequestBuilder markerCreate(UUID opId) {
        return json(
                post("/api/markers"),
                """
        {
          "incidentId": "%s",
          "opId": "%s",
          "type": "CLUE",
          "location": { "type": "Point", "coordinates": [126.913400, 35.163100] },
          "memo": "수색 차수가 바뀐 줄 모르고 남긴 마커",
          "clientTs": "2026-12-02T09:55:00+09:00",
          "clockOffsetMs": 0
        }
        """
                        .formatted(INCIDENT_ID, opId));
    }

    private static MockHttpServletRequestBuilder markerPhotoUploadUrl() {
        return json(
                post("/api/markers/{markerId}/photos/upload-url", MARKER_ID),
                """
        { "contentType": "image/jpeg", "sizeBytes": 1048576 }
        """);
    }

    private static MockHttpServletRequestBuilder photoAttach() {
        return json(
                post("/api/markers/{markerId}/photos/{photoId}/attach", MARKER_ID, PHOTO_ID),
                """
        { "contentType": "image/jpeg", "sizeBytes": 1024 }
        """);
    }

    private static MockHttpServletRequestBuilder photoUploadUrl() {
        return json(
                post("/api/markers/photos/upload-url"),
                """
        {
          "markerId": "%s",
          "incidentId": "%s",
          "opId": "%s",
          "contentType": "image/jpeg",
          "sizeBytes": 1048576
        }
        """
                        .formatted(UUID.randomUUID(), INCIDENT_ID, OP_ID));
    }

    private static MockHttpServletRequestBuilder searchPathStart(UUID searchPathId, UUID opId) {
        return json(
                post("/api/search-paths"),
                """
        {
          "searchPathId": "%s",
          "incidentId": "%s",
          "opId": "%s",
          "clientTs": "2026-12-02T00:50:00Z",
          "clockOffsetMs": 0
        }
        """
                        .formatted(searchPathId, INCIDENT_ID, opId));
    }

    private static MockHttpServletRequestBuilder searchPathStatus(String action) {
        return json(
                patch("/api/search-paths/{searchPathId}", SEARCH_PATH_ID),
                """
        { "action": "%s", "clientTs": "2026-12-02T00:55:00Z" }
        """
                        .formatted(action));
    }

    private static MockHttpServletRequestBuilder searchPathBatch(UUID searchPathId) {
        return json(
                post("/api/search-paths/batch"),
                """
        {
          "incidentId": "%s",
          "opId": "%s",
          "pathId": "%s",
          "points": [
            {
              "pointId": "point-7101-1",
              "lon": 126.913400,
              "lat": 35.163100,
              "speedMps": 1.0,
              "horizontalAccuracyM": 5,
              "clientTs": "2026-12-02T00:58:00Z",
              "locationProvider": "gps"
            },
            {
              "pointId": "point-7101-2",
              "lon": 126.913410,
              "lat": 35.163110,
              "speedMps": 1.0,
              "horizontalAccuracyM": 5,
              "clientTs": "2026-12-02T00:58:05Z",
              "locationProvider": "gps"
            }
          ]
        }
        """
                        .formatted(INCIDENT_ID, OP_ID, searchPathId));
    }

    private static MockHttpServletRequestBuilder dutyShiftStart(UUID opId) {
        return json(
                post("/api/duty-shifts"),
                """
        {
          "incidentId": "%s",
          "opId": "%s",
          "clientTs": "2026-12-02T09:50:00+09:00"
        }
        """
                        .formatted(INCIDENT_ID, opId));
    }

    private static MockHttpServletRequestBuilder dutyShiftEnd(UUID opId) {
        return json(
                patch("/api/duty-shifts/{dutyShiftId}", DUTY_SHIFT_ID),
                """
        {
          "incidentId": "%s",
          "opId": "%s",
          "action": "END",
          "clientTs": "2026-12-02T10:30:00+09:00"
        }
        """
                        .formatted(INCIDENT_ID, opId));
    }

    private static MockHttpServletRequestBuilder handoverMemoCreate(UUID opId) {
        return json(
                post("/api/handover-memos"),
                """
        {
          "incidentId": "%s",
          "opId": "%s",
          "memoTargetType": "OPERATIONAL_PERIOD",
          "memoTargetId": "%s",
          "content": "수색 차수가 바뀐 줄 모르고 남긴 인수인계 메모",
          "clientTs": "2026-12-02T10:20:00+09:00"
        }
        """
                        .formatted(INCIDENT_ID, opId, opId));
    }

    private static MockHttpServletRequestBuilder json(
            MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
