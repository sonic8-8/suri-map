package com.surimap.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.surimap.client.fcm.MockFcmDispatcher;
import com.surimap.client.storage.MockObjectStorageAdapter;
import com.surimap.common.auth.AccountType;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.OrganizationType;
import com.surimap.common.auth.Role;
import com.surimap.external.ExternalAssignment;
import com.surimap.global.auth.SuriMapPrincipal;
import com.surimap.incident.service.IncidentAssignmentImportService;
import com.surimap.incident.service.IncidentCloseService;
import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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

@AutoConfigureMockMvc(addFilters = false)
@TestPropertySource(properties = "surimap.object-storage.provider=mock")
@DisplayName("사건 종료 뒤에 도착한 업무폰 기록")
class ClosedIncidentRecordApiTest extends PostGisIntegrationTestSupport {

    private static final UUID INCIDENT_ID = UUID.fromString("10000000-0000-0000-0000-000000013801");
    private static final UUID SOURCE_INCIDENT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000013802");
    private static final UUID OP_ID = UUID.fromString("70000000-0000-0000-0000-000000013801");
    private static final UUID ACCOUNT_ID = UUID.fromString("62000000-0000-0000-0000-000000013801");
    private static final UUID COMMANDER_ID =
            UUID.fromString("63000000-0000-0000-0000-000000013801");
    private static final UUID POLICE_PHONE_ID =
            UUID.fromString("50000000-0000-0000-0000-000000013801");
    private static final UUID ASSIGNMENT_ID =
            UUID.fromString("61000000-0000-0000-0000-000000013801");
    private static final UUID DUTY_SHIFT_ID =
            UUID.fromString("71000000-0000-0000-0000-000000013801");
    private static final UUID SEARCH_AREA_ID =
            UUID.fromString("72000000-0000-0000-0000-000000013801");
    private static final UUID MARKER_ID = UUID.fromString("73000000-0000-0000-0000-000000013801");
    private static final UUID NEW_MARKER_ID =
            UUID.fromString("73000000-0000-0000-0000-000000013802");
    private static final UUID PHOTO_ID = UUID.fromString("74000000-0000-0000-0000-000000013801");
    private static final UUID NEW_MARKER_PHOTO_ID =
            UUID.fromString("74000000-0000-0000-0000-000000013802");
    private static final UUID SEARCH_PATH_ID =
            UUID.fromString("75000000-0000-0000-0000-000000013801");
    private static final UUID NEW_SEARCH_PATH_ID =
            UUID.fromString("75000000-0000-0000-0000-000000013802");
    private static final Instant BASE_TS = Instant.parse("2026-12-20T00:00:00Z");

    @Autowired private MockMvc mockMvc;
    @Autowired private MockObjectStorageAdapter objectStorage;
    @Autowired private MockFcmDispatcher fcmDispatcher;
    @Autowired private IncidentCloseService incidentCloseService;
    @Autowired private IncidentAssignmentImportService assignmentImportService;

    @BeforeEach
    void seedIncident() {
        Timestamp base = Timestamp.from(BASE_TS);
        jdbcTemplate.execute(
                """
        TRUNCATE TABLE
          event_dispatch_job, idempotency_record, fcm_token, marker_notification, photo, marker,
          handover_memo, search_path_lifecycle_event, search_path_segment, search_path,
          duty_shift, search_area_assignment, search_area, operational_period,
          incident_assignment, account, incident
        CASCADE
        """);
        jdbcTemplate.update(
                """
        INSERT INTO incident (
          id, source_incident_id, title, status, opened_at, version, created_at, updated_at
        )
        VALUES (?, ?, 'Closed incident records', 'OPEN', ?, 1, ?, ?)
        """,
                INCIDENT_ID,
                SOURCE_INCIDENT_ID,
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
          (?, 'acct-closed-app', '{noop}fixture', '현장 계정', 'TEAM', 'MISSING_TEAM',
           'ACTIVE', ?, ?),
          (?, 'acct-closed-command', '{noop}fixture', '지휘 계정', 'COMMAND',
           'MISSING_TEAM', 'ACTIVE', ?, ?)
        """,
                ACCOUNT_ID,
                base,
                base,
                COMMANDER_ID,
                base,
                base);
        jdbcTemplate.update(
                """
        INSERT INTO incident_assignment (
          id, incident_id, account_id, incident_role, assigned_at, created_at, updated_at
        )
        VALUES (?, ?, ?, 'MEMBER', ?, ?, ?), (gen_random_uuid(), ?, ?, 'FIELD_COMMANDER', ?, ?, ?)
        """,
                ASSIGNMENT_ID,
                INCIDENT_ID,
                ACCOUNT_ID,
                base,
                base,
                base,
                INCIDENT_ID,
                COMMANDER_ID,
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
                OP_ID,
                INCIDENT_ID,
                COMMANDER_ID,
                base,
                base,
                base);
        jdbcTemplate.update(
                """
        INSERT INTO duty_shift (
          id, operational_period_id, incident_assignment_id, status,
          started_by_account_id, started_at, version, created_at, updated_at
        )
        VALUES (?, ?, ?, 'ACTIVE', ?, ?, 1, ?, ?)
        """,
                DUTY_SHIFT_ID,
                OP_ID,
                ASSIGNMENT_ID,
                ACCOUNT_ID,
                base,
                base,
                base);
        jdbcTemplate.update(
                """
        INSERT INTO search_path (
          id, duty_shift_id, account_id, status, started_at, version, created_at, updated_at
        )
        VALUES (?, ?, ?, 'RECORDING', ?, 1, ?, ?)
        """,
                SEARCH_PATH_ID,
                DUTY_SHIFT_ID,
                ACCOUNT_ID,
                base,
                base,
                base);
        insertAssignedTeamArea(base);
        insertMarker(base);
        insertFcmTokens(base);
        fcmDispatcher.reset();
        objectStorage.clear();
        insertUploadedPhoto(PHOTO_ID, MARKER_ID, base);
        insertUploadedPhoto(NEW_MARKER_PHOTO_ID, NEW_MARKER_ID, base);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("records")
    @DisplayName("기록 시각이 사건 종료 시각보다 이르면 저장되고 사건, 근무, 수색 경로는 끝난 상태로 남는다")
    void record_before_incident_close_is_saved(WriteRequest write) throws Exception {
        // given
        Instant closedAt = closeIncident();

        // when & then
        performApp(write, closedAt.minusSeconds(60)).andExpect(status().is2xxSuccessful());
        assertEverythingStaysEnded();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("records")
    @DisplayName("기록 시각이 사건 종료 시각과 같으면 저장되고 사건, 근무, 수색 경로는 끝난 상태로 남는다")
    void record_at_incident_close_is_saved(WriteRequest write) throws Exception {
        // given
        Instant closedAt = closeIncident();

        // when & then
        performApp(write, closedAt).andExpect(status().is2xxSuccessful());
        assertEverythingStaysEnded();
    }

    @Test
    @DisplayName("사건 종료 전에 남긴 마커, 사진, 인수인계 메모, 배정 구역 경계 알림은 종료 뒤에 도착해도 DB에 남는다")
    void records_before_incident_close_are_kept_in_database() throws Exception {
        // given
        Instant recordedAt = closeIncident().minusSeconds(60);

        // when
        for (WriteRequest write :
                records()
                        .filter(
                                write ->
                                        List.of(
                                                        "사진을 붙인 마커 생성",
                                                        "마커 수정",
                                                        "사진 첨부",
                                                        "인수인계 메모",
                                                        "배정 구역 경계 알림")
                                                .contains(write.name()))
                        .toList()) {
            performApp(write, recordedAt).andExpect(status().is2xxSuccessful());
        }

        // then
        assertThat(
                        jdbcTemplate.queryForList(
                                """
                SELECT 'marker ' || memo FROM marker
                UNION ALL SELECT 'photo ' || status FROM photo
                UNION ALL SELECT 'memo ' || content FROM handover_memo
                UNION ALL SELECT 'alert ' || alert_type FROM search_area_boundary_alert
                """,
                                String.class))
                .containsExactlyInAnyOrder(
                        "marker 통신이 끊긴 동안 남긴 마커",
                        "marker 고친 마커",
                        "photo ATTACHED",
                        "photo ATTACHED",
                        "memo 계곡 쪽 수색 완료",
                        "alert OUTSIDE_ASSIGNED_AREA");
        assertThat(instant("marker", "occurred_at", NEW_MARKER_ID)).isEqualTo(recordedAt);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("records")
    @DisplayName("기록 시각이 사건 종료 시각보다 뒤이면 409 incident_closed로 거절된다")
    void record_after_incident_close_is_rejected(WriteRequest write) throws Exception {
        // given
        Instant closedAt = closeIncident();

        // when & then
        performApp(write, closedAt.plusMillis(1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("incident_closed")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("records")
    @DisplayName("기록 시각이 없으면 409 incident_closed로 거절된다")
    void record_without_client_time_is_rejected(WriteRequest write) throws Exception {
        // given
        closeIncident();

        // when & then
        performApp(write, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("incident_closed")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("recordsRequiringClientTime")
    @DisplayName("열린 사건으로 보낸 근무 시작과 종료, 인수인계 메모에 기록 시각이 없으면 400으로 거절된다")
    void record_without_client_time_is_rejected_in_open_incident(WriteRequest write)
            throws Exception {
        // when & then
        performApp(write, null).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("열린 사건으로 보낸 마커 생성에 기록 시각이 없으면 409 write_conflict로 거절된다")
    void marker_without_client_time_is_rejected_in_open_incident() throws Exception {
        // when & then
        performApp(markerCreate("마커 생성", "[]"), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("write_conflict")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("recordsWithFcm")
    @DisplayName("사건 종료 뒤에 도착한 실종자 발견과 지원 요청 마커, 배정 구역 경계 알림은 저장되고 FCM은 전송되지 않는다")
    void record_saved_after_incident_close_sends_no_fcm(WriteRequest write) throws Exception {
        // given
        Instant closedAt = closeIncident();
        fcmDispatcher.reset();

        // when
        performApp(write, closedAt.minusSeconds(60)).andExpect(status().isCreated());

        // then
        assertThat(savedRecordsWithFcm()).isEqualTo(1);
        assertThat(fcmDispatcher.getAllDispatches()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("recordsWithFcm")
    @DisplayName("열린 사건에 도착한 실종자 발견과 지원 요청 마커, 배정 구역 경계 알림은 저장되고 FCM이 한 번 전송된다")
    void record_saved_in_open_incident_sends_fcm(WriteRequest write) throws Exception {
        // when
        performApp(write, BASE_TS.plusSeconds(60)).andExpect(status().isCreated());

        // then
        assertThat(savedRecordsWithFcm()).isEqualTo(1);
        assertThat(fcmDispatcher.getAllDispatches()).hasSize(1);
    }

    @ParameterizedTest(name = "종료 시각 기준 {0}초의 점")
    @CsvSource({"'-5,0,5', 2", "'0,5', 1"})
    @DisplayName("GPS 묶음의 일부 점만 사건 종료 시각보다 뒤이면 요청은 성공하고 그 점만 저장되지 않는다")
    void gps_points_after_incident_close_are_not_saved(String offsets, int savedPointCount)
            throws Exception {
        // given
        Instant closedAt = closeIncident();
        List<Instant> pointTimes =
                Arrays.stream(offsets.split(","))
                        .map(offset -> closedAt.plusSeconds(Long.parseLong(offset)))
                        .toList();

        // when
        perform(
                        post("/api/search-paths/batch"),
                        gpsBatch(
                                IntStream.range(0, pointTimes.size())
                                        .mapToObj(i -> gpsPoint(i, json(pointTimes.get(i)), 5))),
                        Channel.APP)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedPointCount", is(savedPointCount)))
                .andExpect(jsonPath("$.excludedPointCount", is(0)));

        // then
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT count(*) FROM search_path_gps_point WHERE search_path_id = ?",
                                Integer.class,
                                SEARCH_PATH_ID))
                .isEqualTo(savedPointCount);
    }

    @Test
    @DisplayName("사건 종료 시각보다 뒤인 GPS 점은 정확도가 낮아도 제외한 점으로 남지 않는다")
    void low_accuracy_gps_point_after_incident_close_is_not_kept_as_excluded_point()
            throws Exception {
        // given
        Instant closedAt = closeIncident();

        // when
        perform(
                        post("/api/search-paths/batch"),
                        gpsBatch(
                                Stream.of(
                                        gpsPoint(0, json(closedAt.minusSeconds(5)), 500),
                                        gpsPoint(1, json(closedAt), 5),
                                        gpsPoint(2, json(closedAt.plusSeconds(5)), 500))),
                        Channel.APP)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.excludedPointCount", is(1)));

        // then
        assertThat(
                        jdbcTemplate.queryForList(
                                "SELECT client_ts FROM search_path_excluded_point WHERE search_path_id = ?",
                                Timestamp.class,
                                SEARCH_PATH_ID))
                .containsExactly(Timestamp.from(closedAt.minusSeconds(5)));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"PAUSE,PAUSED", "RESUME,RESUMED", "END,ENDED"})
    @DisplayName("사건 종료로 끝난 수색 경로에 온 일시정지, 재개, 종료는 수색 경로 이력에만 남는다")
    void late_search_path_action_is_kept_in_lifecycle_history(String action, String eventType)
            throws Exception {
        // given
        Instant closedAt = closeIncident();
        Instant recordedAt = closedAt.minusSeconds(60);

        // when
        performApp(searchPathAction(action), recordedAt)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ENDED")));

        // then
        assertThat(instant("search_path", "ended_at", SEARCH_PATH_ID)).isEqualTo(closedAt);
        assertThat(
                        jdbcTemplate.queryForList(
                                "SELECT client_ts FROM search_path_lifecycle_event"
                                        + " WHERE search_path_id = ? AND event_type = ?",
                                Timestamp.class,
                                SEARCH_PATH_ID,
                                eventType))
                .containsExactly(Timestamp.from(recordedAt));
    }

    @Test
    @DisplayName("사건 종료로 끝난 근무에 근무 종료가 도착해도 처음 끝난 시각은 바뀌지 않는다")
    void late_duty_shift_end_keeps_first_ended_at() throws Exception {
        // given
        Instant closedAt = closeIncident();
        Instant recordedAt = closedAt.minusSeconds(60);

        // when
        performApp(dutyShiftEnd(), recordedAt)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ENDED")));

        // then
        assertThat(instant("duty_shift", "ended_at", DUTY_SHIFT_ID)).isEqualTo(closedAt);
        assertThat(instant("duty_shift", "ended_client_ts", DUTY_SHIFT_ID)).isEqualTo(recordedAt);
    }

    @Test
    @DisplayName("통신이 끊긴 동안 시작한 근무와 수색 경로는 사건 종료 시각에 끝난 상태로 새로 만들어진다")
    void duty_shift_and_search_path_started_offline_are_created_as_ended() throws Exception {
        // given
        jdbcTemplate.update("DELETE FROM search_path WHERE id = ?", SEARCH_PATH_ID);
        jdbcTemplate.update("DELETE FROM duty_shift WHERE id = ?", DUTY_SHIFT_ID);
        Instant closedAt = closeIncident();
        Instant recordedAt = closedAt.minusSeconds(60);

        // when
        UUID dutyShiftId = startDutyShift(recordedAt);
        performApp(searchPathStart(), recordedAt).andExpect(status().isCreated());

        // then
        assertThat(instant("duty_shift", "started_at", dutyShiftId)).isEqualTo(closedAt);
        assertThat(instant("duty_shift", "ended_at", dutyShiftId)).isEqualTo(closedAt);
        assertThat(instant("duty_shift", "started_client_ts", dutyShiftId)).isEqualTo(recordedAt);
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT duty_shift_id FROM search_path WHERE id = ?",
                                UUID.class,
                                NEW_SEARCH_PATH_ID))
                .isEqualTo(dutyShiftId);
        assertThat(instant("search_path", "started_at", NEW_SEARCH_PATH_ID)).isEqualTo(recordedAt);
        assertThat(instant("search_path", "ended_at", NEW_SEARCH_PATH_ID)).isEqualTo(closedAt);
        assertEverythingStaysEnded();
    }

    @Test
    @DisplayName("근무를 끝낸 뒤 통신이 끊긴 동안 다시 시작한 근무는 앞 근무와 따로 만들어진다")
    void duty_shift_restarted_offline_is_created_separately() throws Exception {
        // given
        Instant closedAt = closeIncident();
        performApp(dutyShiftEnd(), closedAt.minusSeconds(120)).andExpect(status().isOk());

        // when
        UUID restartedId = startDutyShift(closedAt.minusSeconds(60));
        UUID startedAgainId = startDutyShift(closedAt.minusSeconds(30));

        // then
        assertThat(restartedId).isNotEqualTo(DUTY_SHIFT_ID);
        assertThat(startedAgainId).isEqualTo(restartedId);
        assertEverythingStaysEnded();
    }

    @Test
    @DisplayName("사건 종료 뒤에 도착한 이전 수색 차수의 근무 시작과 수색 경로 시작은 새 수색 차수를 열 때 끝난 근무에 붙는다")
    void previous_op_duty_shift_start_is_attached_to_duty_shift_ended_by_new_op() throws Exception {
        // given
        perform(
                        operationalPeriodCreate().request().get(),
                        operationalPeriodCreate().body().formatted(json(BASE_TS)),
                        Channel.WEB)
                .andExpect(status().isCreated());
        Instant opEndedAt = instant("duty_shift", "ended_at", DUTY_SHIFT_ID);
        Instant closedAt = closeIncident();

        // when
        UUID firstStartId = startDutyShift(closedAt.minusMillis(1));
        UUID secondStartId = startDutyShift(closedAt);
        performApp(searchPathStart(), closedAt).andExpect(status().isCreated());

        // then
        assertThat(opEndedAt).isBefore(closedAt.minusMillis(1));
        assertThat(List.of(firstStartId, secondStartId)).containsOnly(DUTY_SHIFT_ID);
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT duty_shift_id FROM search_path WHERE id = ?",
                                UUID.class,
                                NEW_SEARCH_PATH_ID))
                .isEqualTo(DUTY_SHIFT_ID);
        assertThat(instant("duty_shift", "ended_at", DUTY_SHIFT_ID)).isEqualTo(opEndedAt);
        assertEverythingStaysEnded();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("webChanges")
    @DisplayName("상황판에서 보낸 변경은 기록 시각이 사건 종료 시각보다 일러도 409 incident_closed로 거절된다")
    void web_change_after_incident_close_is_rejected(WriteRequest write) throws Exception {
        // given
        Instant closedAt = closeIncident();

        // when & then
        perform(
                        write.request().get(),
                        write.body().formatted(json(closedAt.minusSeconds(60))),
                        Channel.WEB)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("incident_closed")));
    }

    @Test
    @DisplayName("종료된 사건의 차수 비교 생성은 409 incident_closed로 거절된다")
    void comparison_after_incident_close_is_rejected() throws Exception {
        // given
        closeIncident();

        // when & then
        perform(
                        post("/api/operational-periods/comparisons"),
                        """
                { "incidentId": "%s", "operationalPeriodIds": ["%s", "%s"] }
                """
                                .formatted(INCIDENT_ID, OP_ID, OP_ID),
                        Channel.WEB)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("incident_closed")));
    }

    @Test
    @DisplayName("종료된 사건의 배정 가져오기는 배정 시각이 사건 종료 시각보다 일러도 incident_closed로 거절된다")
    void assignment_import_after_incident_close_is_rejected() {
        // given
        Instant closedAt = closeIncident();
        ExternalAssignment assignment =
                new ExternalAssignment(
                        "assignment-138",
                        ACCOUNT_ID.toString(),
                        "MEMBER",
                        closedAt.minusSeconds(60).atOffset(ZoneOffset.UTC));

        // when & then
        assertThatThrownBy(
                        () ->
                                assignmentImportService.importAssignmentChanges(
                                        SOURCE_INCIDENT_ID.toString(), List.of(assignment)))
                .hasMessageContaining("incident_closed");
    }

    @Test
    @DisplayName("이미 종료된 사건을 다시 종료하면 incident_closed로 거절되고 처음 종료 시각이 유지된다")
    void closing_closed_incident_again_is_rejected() {
        // given
        Instant closedAt = closeIncident();

        // when & then
        assertThatThrownBy(this::closeIncident).hasMessageContaining("incident_closed");
        assertThat(instant("incident", "closed_at", INCIDENT_ID)).isEqualTo(closedAt);
    }

    static Stream<WriteRequest> records() {
        return Stream.of(
                markerCreate("마커 생성", "[]"),
                markerCreate(
                        "사진을 붙인 마커 생성",
                        """
                [{ "photoId": "%s", "contentType": "image/jpeg", "sizeBytes": 1024 }]"""
                                .formatted(NEW_MARKER_PHOTO_ID)),
                markerUpdate(),
                markerDelete(),
                new WriteRequest(
                        "기존 마커용 사진 업로드 URL 발급",
                        () -> post("/api/markers/{markerId}/photos/upload-url", MARKER_ID),
                        """
                { "contentType": "image/jpeg", "sizeBytes": 1024, "clientTs": %s }
                """),
                new WriteRequest(
                        "새 마커용 사진 업로드 URL 발급",
                        () -> post("/api/markers/photos/upload-url"),
                        """
                {
                  "markerId": "%s", "incidentId": "%s", "opId": "%s",
                  "contentType": "image/jpeg", "sizeBytes": 1024, "clientTs": %%s
                }
                """
                                .formatted(NEW_MARKER_ID, INCIDENT_ID, OP_ID)),
                new WriteRequest(
                        "사진 첨부",
                        () ->
                                post(
                                        "/api/markers/{markerId}/photos/{photoId}/attach",
                                        MARKER_ID,
                                        PHOTO_ID),
                        """
                { "contentType": "image/jpeg", "sizeBytes": 1024, "clientTs": %s }
                """),
                searchPathStart(),
                searchPathAction("PAUSE"),
                searchPathAction("RESUME"),
                searchPathAction("END"),
                new WriteRequest(
                        "GPS 묶음",
                        () -> post("/api/search-paths/batch"),
                        gpsBatch(Stream.of(gpsPoint(0, "%1$s", 5), gpsPoint(1, "%1$s", 5)))),
                dutyShiftStart(),
                dutyShiftEnd(),
                handoverMemo(),
                boundaryAlert());
    }

    static Stream<WriteRequest> recordsRequiringClientTime() {
        return Stream.of(dutyShiftStart(), dutyShiftEnd(), handoverMemo());
    }

    static Stream<WriteRequest> recordsWithFcm() {
        return Stream.of(
                markerCreate("실종자 발견 마커", "PERSON_FOUND", "[]"),
                markerCreate("지원 요청 마커", "SUPPORT_REQUEST", "[]"),
                boundaryAlert());
    }

    static Stream<WriteRequest> webChanges() {
        return Stream.of(markerUpdate(), markerDelete(), handoverMemo(), operationalPeriodCreate());
    }

    private static WriteRequest markerCreate(String name, String photos) {
        return markerCreate(name, "CLUE", photos);
    }

    private static WriteRequest markerCreate(String name, String type, String photos) {
        return new WriteRequest(
                name,
                () -> post("/api/markers"),
                """
                {
                  "id": "%s", "incidentId": "%s", "opId": "%s", "type": "%s",
                  "location": { "type": "Point", "coordinates": [126.913400, 35.163100] },
                  "memo": "통신이 끊긴 동안 남긴 마커", "clientTs": %%s, "clockOffsetMs": 0,
                  "photos": %s
                }
                """
                        .formatted(NEW_MARKER_ID, INCIDENT_ID, OP_ID, type, photos));
    }

    private static WriteRequest markerUpdate() {
        return new WriteRequest(
                "마커 수정",
                () -> patch("/api/markers/{markerId}", MARKER_ID),
                """
                { "version": 1, "memo": "고친 마커", "clientTs": %s }
                """);
    }

    private static WriteRequest markerDelete() {
        return new WriteRequest(
                "마커 삭제",
                () -> delete("/api/markers/{markerId}", MARKER_ID),
                """
                { "version": 1, "reason": "잘못 남긴 마커", "clientTs": %s }
                """);
    }

    private static WriteRequest searchPathStart() {
        return new WriteRequest(
                "수색 경로 시작",
                () -> post("/api/search-paths"),
                """
                {
                  "searchPathId": "%s", "incidentId": "%s", "opId": "%s",
                  "clientTs": %%s, "clockOffsetMs": 0
                }
                """
                        .formatted(NEW_SEARCH_PATH_ID, INCIDENT_ID, OP_ID));
    }

    private static WriteRequest searchPathAction(String action) {
        return new WriteRequest(
                "수색 경로 " + action,
                () -> patch("/api/search-paths/{searchPathId}", SEARCH_PATH_ID),
                """
                { "action": "%s", "clientTs": %%s }
                """
                        .formatted(action));
    }

    private static WriteRequest dutyShiftStart() {
        return new WriteRequest(
                "근무 시작",
                () -> post("/api/duty-shifts"),
                """
                { "incidentId": "%s", "opId": "%s", "clientTs": %%s }
                """
                        .formatted(INCIDENT_ID, OP_ID));
    }

    private static WriteRequest dutyShiftEnd() {
        return new WriteRequest(
                "근무 종료",
                () -> patch("/api/duty-shifts/{dutyShiftId}", DUTY_SHIFT_ID),
                """
                { "incidentId": "%s", "opId": "%s", "action": "END", "clientTs": %%s }
                """
                        .formatted(INCIDENT_ID, OP_ID));
    }

    private static WriteRequest handoverMemo() {
        return new WriteRequest(
                "인수인계 메모",
                () -> post("/api/handover-memos"),
                """
                {
                  "incidentId": "%s", "opId": "%s", "memoTargetType": "OPERATIONAL_PERIOD",
                  "memoTargetId": "%s", "content": "계곡 쪽 수색 완료", "clientTs": %%s
                }
                """
                        .formatted(INCIDENT_ID, OP_ID, OP_ID));
    }

    private static WriteRequest boundaryAlert() {
        return new WriteRequest(
                "배정 구역 경계 알림",
                () ->
                        post("/api/search-area-boundary-alerts")
                                .header("X-PolicePhone-Id", POLICE_PHONE_ID.toString()),
                """
                {
                  "incidentId": "%s", "opId": "%s", "searchAreaId": "%s",
                  "alertType": "OUTSIDE_ASSIGNED_AREA",
                  "location": { "type": "Point", "coordinates": [126.920000, 35.168000] },
                  "clientTs": %%s, "clockOffsetMs": 0
                }
                """
                        .formatted(INCIDENT_ID, OP_ID, SEARCH_AREA_ID));
    }

    private static WriteRequest operationalPeriodCreate() {
        return new WriteRequest(
                "수색 차수 생성",
                () -> post("/api/operational-periods"),
                """
                { "incidentId": "%s", "reason": "RE_SEARCH", "clientTs": %%s }
                """
                        .formatted(INCIDENT_ID));
    }

    private static String gpsBatch(Stream<String> points) {
        return """
                { "incidentId": "%s", "opId": "%s", "pathId": "%s", "points": ["""
                        .formatted(INCIDENT_ID, OP_ID, SEARCH_PATH_ID)
                + points.collect(Collectors.joining(","))
                + "] }";
    }

    private static String gpsPoint(int index, String clientTs, int accuracy) {
        return """
                {
                  "pointId": "point-138-%d", "lon": 126.9134%d, "lat": 35.163100, "speedMps": 1.0,
                  "horizontalAccuracyM": %d, "clientTs": %s, "locationProvider": "gps"
                }
                """
                .formatted(index, index, accuracy, clientTs);
    }

    private static String json(Instant clientTs) {
        return clientTs == null ? "null" : "\"" + clientTs + "\"";
    }

    private Instant closeIncident() {
        incidentCloseService.closeIncidentFromMock112(SOURCE_INCIDENT_ID, "실종자 발견");
        return instant("incident", "closed_at", INCIDENT_ID);
    }

    private UUID startDutyShift(Instant recordedAt) throws Exception {
        return UUID.fromString(
                JsonPath.read(
                        performApp(dutyShiftStart(), recordedAt)
                                .andExpect(status().isCreated())
                                .andReturn()
                                .getResponse()
                                .getContentAsString(),
                        "$.id"));
    }

    private void assertEverythingStaysEnded() {
        assertThat(
                        jdbcTemplate.queryForList(
                                """
                SELECT status FROM incident
                UNION SELECT status FROM duty_shift
                UNION SELECT status FROM search_path
                """,
                                String.class))
                .containsExactlyInAnyOrder("CLOSED", "ENDED");
    }

    private int savedRecordsWithFcm() {
        return jdbcTemplate.queryForObject(
                """
                SELECT (SELECT count(*) FROM marker WHERE id = ?)
                     + (SELECT count(*) FROM search_area_boundary_alert)
                """,
                Integer.class,
                NEW_MARKER_ID);
    }

    private void insertFcmTokens(Timestamp base) {
        jdbcTemplate.update(
                """
        INSERT INTO fcm_token (
          id, account_id, police_phone_id, app_instance_id, token_hash, token_ciphertext, status,
          created_at, last_registered_at
        )
        VALUES
          (gen_random_uuid(), ?, ?, 'app', 'hash-app', 'cipher:token-app', 'ACTIVE', ?, ?),
          (gen_random_uuid(), ?, gen_random_uuid(), 'command', 'hash-command',
           'cipher:token-command', 'ACTIVE', ?, ?)
        """,
                ACCOUNT_ID,
                POLICE_PHONE_ID,
                base,
                base,
                COMMANDER_ID,
                base,
                base);
    }

    private void insertAssignedTeamArea(Timestamp base) {
        jdbcTemplate.update(
                """
        INSERT INTO search_area (
          id, operational_period_id, parent_search_area_id, name, area_level, geometry, status,
          version, created_by_account_id, created_at, updated_at
        )
        VALUES (
          ?, ?, NULL, '현장 팀 담당 구역', 'TEAM',
          ST_MakeEnvelope(126.910000, 35.160000, 126.918000, 35.166000, 4326),
          'ACTIVE', 1, ?, ?, ?
        )
        """,
                SEARCH_AREA_ID,
                OP_ID,
                COMMANDER_ID,
                base,
                base);
        jdbcTemplate.update(
                """
        INSERT INTO search_area_assignment (
          id, search_area_id, assigned_account_id, assigned_by_account_id, assigned_at, status,
          created_at, updated_at
        )
        VALUES (gen_random_uuid(), ?, ?, ?, ?, 'ACTIVE', ?, ?)
        """,
                SEARCH_AREA_ID,
                ACCOUNT_ID,
                COMMANDER_ID,
                base,
                base,
                base);
    }

    private void insertMarker(Timestamp base) {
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
    }

    private void insertUploadedPhoto(UUID photoId, UUID markerId, Timestamp base) {
        String objectKey = photoId + ".jpg";
        jdbcTemplate.update(
                """
        INSERT INTO photo (
          id, marker_id, object_key, status, content_type, size_bytes, upload_url_expires_at,
          version, created_at, updated_at
        )
        VALUES (?, ?, ?, 'PENDING_UPLOAD', 'image/jpeg', 1024, NOW() + INTERVAL '15 minutes',
          1, ?, ?)
        """,
                photoId,
                markerId,
                objectKey,
                base,
                base);
        objectStorage.simulateUpload(objectKey, "image/jpeg", 1024);
    }

    private Instant instant(String table, String column, UUID id) {
        Timestamp value =
                jdbcTemplate.queryForObject(
                        "SELECT %s FROM %s WHERE id = ?".formatted(column, table),
                        Timestamp.class,
                        id);
        return value == null ? null : value.toInstant();
    }

    private ResultActions performApp(WriteRequest write, Instant clientTs) throws Exception {
        return perform(write.request().get(), write.body().formatted(json(clientTs)), Channel.APP);
    }

    private ResultActions perform(
            MockHttpServletRequestBuilder request, String body, Channel channel) throws Exception {
        boolean app = channel == Channel.APP;
        TestSecurityContextHolder.setAuthentication(
                new SuriMapPrincipal(
                        (app ? ACCOUNT_ID : COMMANDER_ID).toString(),
                        app ? AccountType.TEAM : AccountType.COMMAND,
                        OrganizationType.MISSING_TEAM,
                        channel,
                        app ? POLICE_PHONE_ID.toString() : null,
                        List.of(
                                new SimpleGrantedAuthority(
                                        (app ? Role.MEMBER : Role.FIELD_COMMANDER).name()))));
        return mockMvc.perform(
                request.header("X-Client-Channel", channel.name())
                        .header("Authorization", "Bearer token")
                        .header("Idempotency-Key", "idem-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    record WriteRequest(String name, Supplier<MockHttpServletRequestBuilder> request, String body) {

        @Override
        public String toString() {
            return name;
        }
    }
}
