package com.surimap.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.surimap.client.storage.MockObjectStorageAdapter;
import com.surimap.common.auth.AccountType;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.OrganizationType;
import com.surimap.common.auth.Role;
import com.surimap.global.auth.SuriMapPrincipal;
import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
@DisplayName("업무폰 기록의 기록 시각 저장")
class AppRecordClientTimeApiTest extends PostGisIntegrationTestSupport {

    private static final UUID INCIDENT_ID = UUID.fromString("10000000-0000-0000-0000-000000013701");
    private static final UUID OP_ID = UUID.fromString("70000000-0000-0000-0000-000000013701");
    private static final UUID ACCOUNT_ID = UUID.fromString("62000000-0000-0000-0000-000000013701");
    private static final UUID COMMANDER_ID =
            UUID.fromString("63000000-0000-0000-0000-000000013701");
    private static final UUID ASSIGNMENT_ID =
            UUID.fromString("61000000-0000-0000-0000-000000013701");
    private static final UUID DUTY_SHIFT_ID =
            UUID.fromString("71000000-0000-0000-0000-000000013701");
    private static final UUID MARKER_ID = UUID.fromString("73000000-0000-0000-0000-000000013701");
    private static final UUID REFERENCE_MARKER_ID =
            UUID.fromString("73000000-0000-0000-0000-000000013702");
    private static final Instant BASE_TS = Instant.parse("2026-12-20T00:00:00Z");
    private static final String CLIENT_TS = "2026-12-20T09:05:00+09:00";
    private static final Instant RECORDED_AT = Instant.parse("2026-12-20T00:05:00Z");

    @Autowired private MockMvc mockMvc;
    @Autowired private MockObjectStorageAdapter objectStorage;

    @BeforeEach
    void seedIncident() {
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
        VALUES (?, gen_random_uuid(), 'Client time incident', 'OPEN', ?, 1, ?, ?)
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
          (?, 'acct-client-time-app', '{noop}fixture', '현장 계정', 'TEAM', 'MISSING_TEAM',
           'ACTIVE', ?, ?),
          (?, 'acct-client-time-command', '{noop}fixture', '지휘 계정', 'COMMAND',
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
        insertMarker(MARKER_ID, ACCOUNT_ID, "APP");
        objectStorage.clear();
    }

    @Test
    @DisplayName("근무 시작의 기록 시각이 서버에서 근무를 시작한 시각과 따로 저장된다")
    void duty_shift_start_stores_client_time() throws Exception {
        // given
        jdbcTemplate.update("DELETE FROM duty_shift WHERE id = ?", DUTY_SHIFT_ID);

        // when
        String response =
                body(
                        performApp(
                                post("/api/duty-shifts"),
                                """
                { "incidentId": "%s", "opId": "%s", "clientTs": "%s" }
                """
                                        .formatted(INCIDENT_ID, OP_ID, CLIENT_TS)));

        // then
        UUID dutyShiftId = UUID.fromString(JsonPath.read(response, "$.id"));
        assertThat(instant("duty_shift", "started_client_ts", dutyShiftId)).isEqualTo(RECORDED_AT);
        assertThat(instant("duty_shift", "started_at", dutyShiftId)).isAfter(RECORDED_AT);
    }

    @Test
    @DisplayName("근무 종료의 기록 시각이 서버에서 근무를 끝낸 시각과 따로 저장된다")
    void duty_shift_end_stores_client_time() throws Exception {
        // when
        endDutyShift(CLIENT_TS);

        // then
        assertThat(instant("duty_shift", "ended_client_ts", DUTY_SHIFT_ID)).isEqualTo(RECORDED_AT);
        assertThat(instant("duty_shift", "ended_at", DUTY_SHIFT_ID)).isAfter(RECORDED_AT);
    }

    @Test
    @DisplayName("이미 끝난 근무에 근무 종료가 늦게 도착하면 처음 끝난 시각은 그대로 두고 첫 근무 종료의 기록 시각만 저장된다")
    void late_duty_shift_end_stores_first_client_time_only() throws Exception {
        // given
        Instant firstEndedAt = BASE_TS.plusSeconds(600);
        jdbcTemplate.update(
                "UPDATE duty_shift SET status = 'ENDED', ended_at = ? WHERE id = ?",
                Timestamp.from(firstEndedAt),
                DUTY_SHIFT_ID);

        // when
        endDutyShift(CLIENT_TS);
        endDutyShift("2026-12-20T09:07:00+09:00");

        // then
        assertThat(instant("duty_shift", "ended_client_ts", DUTY_SHIFT_ID)).isEqualTo(RECORDED_AT);
        assertThat(instant("duty_shift", "ended_at", DUTY_SHIFT_ID)).isEqualTo(firstEndedAt);
    }

    @Test
    @DisplayName("인수인계 메모의 기록 시각이 서버 도착 시각과 따로 저장된다")
    void handover_memo_stores_client_time() throws Exception {
        // when
        String response =
                body(
                        performApp(
                                post("/api/handover-memos"),
                                """
                {
                  "incidentId": "%s", "opId": "%s", "memoTargetType": "OPERATIONAL_PERIOD",
                  "memoTargetId": "%s", "content": "계곡 쪽 수색 완료", "clientTs": "%s"
                }
                """
                                        .formatted(INCIDENT_ID, OP_ID, OP_ID, CLIENT_TS)));

        // then
        UUID memoId = UUID.fromString(JsonPath.read(response, "$.id"));
        assertThat(instant("handover_memo", "client_ts", memoId)).isEqualTo(RECORDED_AT);
        assertThat(instant("handover_memo", "created_at", memoId)).isAfter(RECORDED_AT);
    }

    @Test
    @DisplayName("업무폰에서 보낸 마커 수정의 기록 시각이 서버 도착 시각과 따로 저장된다")
    void marker_update_stores_client_time() throws Exception {
        // when
        body(
                performApp(
                        patch("/api/markers/{markerId}", MARKER_ID),
                        """
                { "version": 1, "memo": "고친 마커", "clientTs": "%s" }
                """
                                .formatted(CLIENT_TS)));

        // then
        assertThat(instant("marker", "updated_client_ts", MARKER_ID)).isEqualTo(RECORDED_AT);
        assertThat(instant("marker", "updated_at", MARKER_ID)).isAfter(RECORDED_AT);
    }

    @Test
    @DisplayName("업무폰에서 보낸 마커 삭제의 기록 시각이 서버 도착 시각과 따로 저장된다")
    void marker_delete_stores_client_time() throws Exception {
        // when
        body(
                performApp(
                        delete("/api/markers/{markerId}", MARKER_ID),
                        """
                { "version": 1, "reason": "잘못 남긴 마커", "clientTs": "%s" }
                """
                                .formatted(CLIENT_TS)));

        // then
        assertThat(instant("marker", "updated_client_ts", MARKER_ID)).isEqualTo(RECORDED_AT);
        assertThat(instant("marker", "updated_at", MARKER_ID)).isAfter(RECORDED_AT);
    }

    @Test
    @DisplayName("상황판에서는 기록 시각 없이 마커를 고치고 지울 수 있다")
    void web_marker_update_and_delete_without_client_time_succeed() throws Exception {
        // given
        insertMarker(REFERENCE_MARKER_ID, COMMANDER_ID, "MOCK_SEED");

        // when
        body(
                performWeb(
                        patch("/api/markers/{markerId}", REFERENCE_MARKER_ID),
                        """
                { "version": 1, "memo": "상황판에서 고친 마커" }
                """));
        body(
                performWeb(
                        delete("/api/markers/{markerId}", REFERENCE_MARKER_ID),
                        """
                { "version": 2, "reason": "상황판에서 지운 마커" }
                """));

        // then
        assertThat(instant("marker", "updated_client_ts", REFERENCE_MARKER_ID)).isNull();
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT status FROM marker WHERE id = ?",
                                String.class,
                                REFERENCE_MARKER_ID))
                .isEqualTo("DELETED");
    }

    @Test
    @DisplayName("기존 마커에 붙인 사진의 기록 시각이 업로드 URL 발급 때부터 저장되고 첨부된 시각과 구분된다")
    void photo_on_existing_marker_stores_client_time() throws Exception {
        // when
        UUID photoId = requestPhotoUploadUrl();
        Instant clientTsBeforeAttach = instant("photo", "client_ts", photoId);
        attachPhoto(photoId);

        // then
        assertThat(clientTsBeforeAttach).isEqualTo(RECORDED_AT);
        assertThat(instant("photo", "client_ts", photoId)).isEqualTo(RECORDED_AT);
        assertThat(instant("photo", "attached_at", photoId)).isAfter(RECORDED_AT);
    }

    @Test
    @DisplayName("마커를 수정한 뒤 더 이른 기록 시각의 사진을 첨부해도 마커 수정의 기록 시각이 남는다")
    void photo_attached_after_marker_update_keeps_marker_client_time() throws Exception {
        // given
        body(
                performApp(
                        patch("/api/markers/{markerId}", MARKER_ID),
                        """
                { "version": 1, "memo": "고친 마커", "clientTs": "2026-12-20T09:10:00+09:00" }
                """));

        // when
        UUID photoId = requestPhotoUploadUrl();
        attachPhoto(photoId);

        // then
        assertThat(instant("marker", "updated_client_ts", MARKER_ID))
                .isEqualTo(Instant.parse("2026-12-20T00:10:00Z"));
        assertThat(instant("photo", "client_ts", photoId)).isEqualTo(RECORDED_AT);
    }

    @Test
    @DisplayName("새 마커와 함께 보낸 사진에는 마커의 기록 시각이 아니라 사진의 기록 시각이 저장된다")
    void photo_on_new_marker_stores_its_own_client_time() throws Exception {
        // given
        UUID markerId = UUID.randomUUID();
        String uploadUrl =
                body(
                        performApp(
                                post("/api/markers/photos/upload-url"),
                                """
                {
                  "markerId": "%s", "incidentId": "%s", "opId": "%s",
                  "contentType": "image/jpeg", "sizeBytes": 1024, "clientTs": "%s"
                }
                """
                                        .formatted(markerId, INCIDENT_ID, OP_ID, CLIENT_TS)));
        UUID photoId = UUID.fromString(JsonPath.read(uploadUrl, "$.photoId"));
        Instant clientTsBeforeAttach = instant("photo", "client_ts", photoId);
        simulateUpload(photoId);

        // when
        body(
                performApp(
                        post("/api/markers"),
                        """
                {
                  "id": "%s", "incidentId": "%s", "opId": "%s", "type": "CLUE",
                  "location": { "type": "Point", "coordinates": [126.913400, 35.163100] },
                  "memo": "사진을 붙인 마커", "clientTs": "2026-12-20T09:08:00+09:00",
                  "clockOffsetMs": 0,
                  "photos": [
                    {
                      "photoId": "%s", "contentType": "image/jpeg", "sizeBytes": 1024,
                      "clientTs": "%s"
                    }
                  ]
                }
                """
                                .formatted(markerId, INCIDENT_ID, OP_ID, photoId, CLIENT_TS)));

        // then
        assertThat(clientTsBeforeAttach).isEqualTo(RECORDED_AT);
        assertThat(instant("photo", "client_ts", photoId)).isEqualTo(RECORDED_AT);
        assertThat(instant("photo", "attached_at", photoId)).isAfter(RECORDED_AT);
    }

    private UUID requestPhotoUploadUrl() throws Exception {
        String uploadUrl =
                body(
                        performApp(
                                post("/api/markers/{markerId}/photos/upload-url", MARKER_ID),
                                """
                { "contentType": "image/jpeg", "sizeBytes": 1024, "clientTs": "%s" }
                """
                                        .formatted(CLIENT_TS)));
        return UUID.fromString(JsonPath.read(uploadUrl, "$.photoId"));
    }

    private void attachPhoto(UUID photoId) throws Exception {
        simulateUpload(photoId);
        body(
                performApp(
                        post("/api/markers/{markerId}/photos/{photoId}/attach", MARKER_ID, photoId),
                        """
                { "contentType": "image/jpeg", "sizeBytes": 1024, "clientTs": "%s" }
                """
                                .formatted(CLIENT_TS)));
    }

    private void endDutyShift(String clientTs) throws Exception {
        body(
                performApp(
                        patch("/api/duty-shifts/{dutyShiftId}", DUTY_SHIFT_ID),
                        """
                { "incidentId": "%s", "opId": "%s", "action": "END", "clientTs": "%s" }
                """
                                .formatted(INCIDENT_ID, OP_ID, clientTs)));
    }

    private void insertMarker(UUID markerId, UUID accountId, String source) {
        Timestamp base = Timestamp.from(BASE_TS);
        jdbcTemplate.update(
                """
        INSERT INTO marker (
          id, incident_id, operational_period_id, marker_type, location,
          occurred_at, created_by_account_id, marker_source, status, version, created_at, updated_at
        )
        VALUES (?, ?, ?, 'CLUE', ST_SetSRID(ST_MakePoint(126.913400, 35.163100), 4326),
          ?, ?, ?, 'ACTIVE', 1, ?, ?)
        """,
                markerId,
                INCIDENT_ID,
                OP_ID,
                base,
                accountId,
                source,
                base,
                base);
    }

    private void simulateUpload(UUID photoId) {
        objectStorage.simulateUpload(
                jdbcTemplate.queryForObject(
                        "SELECT object_key FROM photo WHERE id = ?", String.class, photoId),
                "image/jpeg",
                1024);
    }

    private Instant instant(String table, String column, UUID id) {
        Timestamp value =
                jdbcTemplate.queryForObject(
                        "SELECT %s FROM %s WHERE id = ?".formatted(column, table),
                        Timestamp.class,
                        id);
        return value == null ? null : value.toInstant();
    }

    private ResultActions performApp(MockHttpServletRequestBuilder request, String body)
            throws Exception {
        return perform(request, body, ACCOUNT_ID, AccountType.TEAM, Channel.APP, Role.MEMBER);
    }

    private ResultActions performWeb(MockHttpServletRequestBuilder request, String body)
            throws Exception {
        return perform(
                request,
                body,
                COMMANDER_ID,
                AccountType.COMMAND,
                Channel.WEB,
                Role.FIELD_COMMANDER);
    }

    private ResultActions perform(
            MockHttpServletRequestBuilder request,
            String body,
            UUID accountId,
            AccountType accountType,
            Channel channel,
            Role role)
            throws Exception {
        TestSecurityContextHolder.setAuthentication(
                new SuriMapPrincipal(
                        accountId.toString(),
                        accountType,
                        OrganizationType.MISSING_TEAM,
                        channel,
                        null,
                        List.of(new SimpleGrantedAuthority(role.name()))));
        return mockMvc.perform(
                request.header("X-Client-Channel", channel.name())
                        .header("Authorization", "Bearer token")
                        .header("Idempotency-Key", "idem-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    private static String body(ResultActions result) throws Exception {
        return result.andExpect(status().is2xxSuccessful())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }
}
