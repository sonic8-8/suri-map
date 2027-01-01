package com.surimap.app.controller.sync;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.surimap.common.auth.AccountType;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.OrganizationType;
import com.surimap.common.auth.Role;
import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import com.surimap.support.auth.WithMockAccount;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@DisplayName("L4-T07D Outbox requeue diagnostics contract")
class OutboxRequeueContractTest extends PostGisIntegrationTestSupport {

    private static final String FORMERLY_HARDCODED_CLOSED_INCIDENT_ID =
            "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaa0012";

    @Autowired private MockMvc mockMvc;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-04-28T00:00:41Z"), ZoneId.of("Asia/Seoul"));
        }
    }

    @BeforeEach
    void seedIncidents() {
        jdbcTemplate.execute("TRUNCATE TABLE incident CASCADE");
        insertIncident(OutboxRetryDiagnosticsFixtures.INCIDENT_ID, "OPEN");
        insertIncident(FORMERLY_HARDCODED_CLOSED_INCIDENT_ID, "OPEN");
        insertIncident(OutboxRetryDiagnosticsFixtures.CLOSED_INCIDENT_ID, "CLOSED");
    }

    @Test
    @WithMockAccount(policePhoneId = OutboxRetryDiagnosticsFixtures.ASSIGNED_AUTH_POLICE_PHONE_ID)
    @DisplayName("예전에 서버 코드에 종료 사건으로 적혀 있던 사건 ID라도 진행 중인 사건이면 재요청이 접수된다")
    void requeue_for_open_incident_is_not_rejected_by_incident_id() throws Exception {
        mockMvc.perform(
                        post(OutboxRetryDiagnosticsFixtures.API_PATH)
                                .header(
                                        OutboxRetryDiagnosticsFixtures.POLICE_PHONE_HEADER,
                                        OutboxRetryDiagnosticsFixtures
                                                .ASSIGNED_AUTH_POLICE_PHONE_ID)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        OutboxRetryDiagnosticsFixtures.NETWORK_RESTORED_REQUEUE
                                                .json()
                                                .replace(
                                                        OutboxRetryDiagnosticsFixtures.INCIDENT_ID,
                                                        FORMERLY_HARDCODED_CLOSED_INCIDENT_ID)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.accepted", is(true)));
    }

    @ParameterizedTest
    @CsvSource({
        "operationId, ''",
        "incidentId, ''",
        "incidentId, inc-precinct-closed-001",
        "reason, ''",
        "clientTs, ''",
        "clientTs, 오늘",
        "clockSyncedAt, 오늘"
    })
    @WithMockAccount(policePhoneId = OutboxRetryDiagnosticsFixtures.ASSIGNED_AUTH_POLICE_PHONE_ID)
    @DisplayName("필수 값이 비었거나 사건 ID, 시각 형식이 틀린 재요청은 400으로 거절된다")
    void requeue_with_invalid_input_returns_bad_request(String field, String value)
            throws Exception {
        String body =
                OutboxRetryDiagnosticsFixtures.NETWORK_RESTORED_REQUEUE
                        .json()
                        .replaceFirst(
                                "\"" + field + "\": \"[^\"]*\"",
                                "\"" + field + "\": \"" + value + "\"");

        mockMvc.perform(
                        post(OutboxRetryDiagnosticsFixtures.API_PATH)
                                .header(
                                        OutboxRetryDiagnosticsFixtures.POLICE_PHONE_HEADER,
                                        OutboxRetryDiagnosticsFixtures
                                                .ASSIGNED_AUTH_POLICE_PHONE_ID)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockAccount(policePhoneId = OutboxRetryDiagnosticsFixtures.ASSIGNED_AUTH_POLICE_PHONE_ID)
    void appRequeueRequestReturnsAcceptedDiagnosticContract() throws Exception {
        mockMvc.perform(
                        post(OutboxRetryDiagnosticsFixtures.API_PATH)
                                .header("Authorization", "Bearer app-token-sync")
                                .header(
                                        OutboxRetryDiagnosticsFixtures.POLICE_PHONE_HEADER,
                                        OutboxRetryDiagnosticsFixtures
                                                .ASSIGNED_AUTH_POLICE_PHONE_ID)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        OutboxRetryDiagnosticsFixtures.NETWORK_RESTORED_REQUEUE
                                                .json()))
                .andExpect(status().isAccepted())
                .andExpect(
                        jsonPath(
                                "$.operationId",
                                is(
                                        OutboxRetryDiagnosticsFixtures.NETWORK_RESTORED_REQUEUE
                                                .operationId())))
                .andExpect(jsonPath("$.accepted", is(true)))
                .andExpect(jsonPath("$.serverTs").exists())
                .andExpect(jsonPath("$.outboxStatus", is("PENDING")))
                .andExpect(jsonPath("$.retryable", is(true)))
                .andExpect(jsonPath("$.diagnosticState", is("RETRYABLE")))
                .andExpect(jsonPath("$.userSafeFailureCategory", is("RETRYABLE_NETWORK")))
                .andExpect(jsonPath("$.lastError").doesNotExist());
    }

    @Test
    @WithMockAccount(policePhoneId = OutboxRetryDiagnosticsFixtures.ASSIGNED_AUTH_POLICE_PHONE_ID)
    void staleClockRequeueReturnsRetryableClockDiagnosticWithoutRawInternalError()
            throws Exception {
        mockMvc.perform(
                        post(OutboxRetryDiagnosticsFixtures.API_PATH)
                                .header(
                                        OutboxRetryDiagnosticsFixtures.POLICE_PHONE_HEADER,
                                        OutboxRetryDiagnosticsFixtures
                                                .ASSIGNED_AUTH_POLICE_PHONE_ID)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(OutboxRetryDiagnosticsFixtures.STALE_CLOCK_REQUEUE.json()))
                .andExpect(status().isAccepted())
                .andExpect(
                        jsonPath(
                                "$.operationId",
                                is(
                                        OutboxRetryDiagnosticsFixtures.STALE_CLOCK_REQUEUE
                                                .operationId())))
                .andExpect(jsonPath("$.accepted", is(false)))
                .andExpect(jsonPath("$.outboxStatus", is("FAILED_RETRYABLE")))
                .andExpect(jsonPath("$.retryable", is(true)))
                .andExpect(jsonPath("$.diagnosticState", is("RETRYABLE")))
                .andExpect(jsonPath("$.userSafeFailureCategory", is("CLOCK_RESYNC_REQUIRED")))
                .andExpect(jsonPath("$.lastError").doesNotExist())
                .andExpect(content().string(not(containsString("clock_skew_exceeded"))));
    }

    @Test
    @WithMockAccount(policePhoneId = OutboxRetryDiagnosticsFixtures.ASSIGNED_AUTH_POLICE_PHONE_ID)
    void closedIncidentRequeueReturnsTerminalDiagnosticWithoutPostCloseInternalError()
            throws Exception {
        mockMvc.perform(
                        post(OutboxRetryDiagnosticsFixtures.API_PATH)
                                .header(
                                        OutboxRetryDiagnosticsFixtures.POLICE_PHONE_HEADER,
                                        OutboxRetryDiagnosticsFixtures
                                                .ASSIGNED_AUTH_POLICE_PHONE_ID)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        OutboxRetryDiagnosticsFixtures.CLOSED_INCIDENT_REQUEUE
                                                .json()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("incident_closed")))
                .andExpect(jsonPath("$.outboxStatus", is("FAILED_FINAL")))
                .andExpect(jsonPath("$.retryable").doesNotExist())
                .andExpect(jsonPath("$.diagnosticState").doesNotExist())
                .andExpect(jsonPath("$.userSafeFailureCategory").doesNotExist())
                .andExpect(jsonPath("$.lastError").doesNotExist())
                .andExpect(content().string(not(containsString("post_close_requeue_rejected"))));
    }

    @ParameterizedTest(name = "기록 시각: {0}, 응답 상태: {1}")
    @CsvSource({
        "2026-04-28T11:59:59.999Z, 202",
        "2026-04-28T12:00:00Z, 202",
        "2026-04-28T12:00:00.001Z, 409"
    })
    @WithMockAccount(policePhoneId = OutboxRetryDiagnosticsFixtures.ASSIGNED_AUTH_POLICE_PHONE_ID)
    @DisplayName("종료된 사건의 재요청은 기록 시각이 사건 종료 시각 이전이거나 같으면 접수되고 뒤이면 409로 거절된다")
    void requeue_for_closed_incident_is_judged_by_recorded_time(String recordedAt, int status)
            throws Exception {
        // given
        jdbcTemplate.update(
                "UPDATE incident SET closed_at = '2026-04-28T12:00:00Z' WHERE id = ?::uuid",
                OutboxRetryDiagnosticsFixtures.CLOSED_INCIDENT_ID);
        String body =
                OutboxRetryDiagnosticsFixtures.CLOSED_INCIDENT_REQUEUE
                        .json()
                        .replaceFirst("\\{", "{\"recordedAt\": \"" + recordedAt + "\",");

        // when & then
        mockMvc.perform(
                        post(OutboxRetryDiagnosticsFixtures.API_PATH)
                                .header(
                                        OutboxRetryDiagnosticsFixtures.POLICE_PHONE_HEADER,
                                        OutboxRetryDiagnosticsFixtures
                                                .ASSIGNED_AUTH_POLICE_PHONE_ID)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().is(status));
    }

    @Test
    @WithMockAccount(
            channel = Channel.WEB,
            accountType = AccountType.COMMAND,
            organizationType = OrganizationType.POLICE_SUBSTATION,
            roles = Role.FIELD_COMMANDER)
    void webRequeueRequestIsRejectedWithChannelNotAllowed() throws Exception {
        mockMvc.perform(
                        post(OutboxRetryDiagnosticsFixtures.API_PATH)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        OutboxRetryDiagnosticsFixtures.NETWORK_RESTORED_REQUEUE
                                                .json()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error", is("channel_not_allowed")));
    }

    @Test
    @WithMockAccount(
            channel = Channel.APP,
            accountType = AccountType.TEAM,
            organizationType = OrganizationType.MISSING_TEAM)
    void appRequeueRequestWithoutPolicePhoneSessionIsRejectedWithPolicePhoneRequired()
            throws Exception {
        mockMvc.perform(
                        post(OutboxRetryDiagnosticsFixtures.API_PATH)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        OutboxRetryDiagnosticsFixtures.NETWORK_RESTORED_REQUEUE
                                                .json()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("police_phone_required")));
    }

    @Test
    @WithMockAccount(policePhoneId = OutboxRetryDiagnosticsFixtures.ASSIGNED_AUTH_POLICE_PHONE_ID)
    void appRequeueRequestWithoutPolicePhoneHeaderIsRejectedWithPolicePhoneRequired()
            throws Exception {
        mockMvc.perform(
                        post(OutboxRetryDiagnosticsFixtures.API_PATH)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        OutboxRetryDiagnosticsFixtures.NETWORK_RESTORED_REQUEUE
                                                .json()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("police_phone_required")))
                .andExpect(jsonPath("$.retryable", is(false)))
                .andExpect(jsonPath("$.outboxStatus").doesNotExist());
    }

    @Test
    @WithMockAccount(
            policePhoneId = OutboxRetryDiagnosticsFixtures.UNREGISTERED_AUTH_POLICE_PHONE_ID)
    void appRequeueRequestWithUnregisteredPolicePhoneIsAccepted() throws Exception {
        mockMvc.perform(
                        post(OutboxRetryDiagnosticsFixtures.API_PATH)
                                .header(
                                        OutboxRetryDiagnosticsFixtures.POLICE_PHONE_HEADER,
                                        OutboxRetryDiagnosticsFixtures
                                                .UNREGISTERED_AUTH_POLICE_PHONE_ID)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        OutboxRetryDiagnosticsFixtures.NETWORK_RESTORED_REQUEUE
                                                .json()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.accepted", is(true)));
    }

    @Test
    @WithMockAccount(policePhoneId = OutboxRetryDiagnosticsFixtures.UNASSIGNED_AUTH_POLICE_PHONE_ID)
    void appRequeueRequestWithRegisteredPhoneWithoutAccountOwnershipIsAccepted() throws Exception {
        mockMvc.perform(
                        post(OutboxRetryDiagnosticsFixtures.API_PATH)
                                .header(
                                        OutboxRetryDiagnosticsFixtures.POLICE_PHONE_HEADER,
                                        OutboxRetryDiagnosticsFixtures
                                                .UNASSIGNED_AUTH_POLICE_PHONE_ID)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        OutboxRetryDiagnosticsFixtures.NETWORK_RESTORED_REQUEUE
                                                .json()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.accepted", is(true)))
                .andExpect(jsonPath("$.outboxStatus", is("PENDING")));
    }

    private void insertIncident(String incidentId, String status) {
        jdbcTemplate.update(
                """
        INSERT INTO incident (
          id, source_incident_id, title, status, opened_at, closed_at, version, created_at, updated_at
        )
        VALUES (?::uuid, gen_random_uuid(), 'Outbox requeue incident', ?, NOW(),
                CASE WHEN ? = 'CLOSED' THEN NOW() END, 1, NOW(), NOW())
        """,
                incidentId,
                status,
                status);
    }
}
