package com.surimap.app.controller.sync;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.surimap.common.auth.AccountType;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.OrganizationType;
import com.surimap.common.auth.Role;
import com.surimap.policephone.PolicePhoneDbFixtureSupport;
import com.surimap.support.auth.WithMockAccount;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DisplayName("L4-T07A sync clock contract")
class SyncClockContractTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-04-28T00:00:41Z"), ZoneId.of("Asia/Seoul"));
        }
    }

    @BeforeEach
    void ensureS1_2GuardFixtures() {
        PolicePhoneDbFixtureSupport.ensureGuardFixtures(jdbcTemplate);
    }

    @Test
    @WithMockAccount(
            channel = Channel.APP,
            accountType = AccountType.TEAM,
            organizationType = OrganizationType.MISSING_TEAM,
            policePhoneId = SyncClockContractFixtures.ASSIGNED_POLICE_PHONE_ID)
    @DisplayName("POST /api/sync/clock는 client/server clock offset contract를 반환한다")
    void post_sync_clock_returns_clock_offset_contract() throws Exception {
        mockMvc.perform(
                        post("/api/sync/clock")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("Authorization", "Bearer test-token")
                                .header(
                                        SyncClockContractFixtures.POLICE_PHONE_HEADER,
                                        SyncClockContractFixtures.ASSIGNED_POLICE_PHONE_ID)
                                .content(SyncClockContractFixtures.requestBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clientTs").value(SyncClockContractFixtures.CLIENT_TS))
                .andExpect(jsonPath("$.serverTs").value(SyncClockContractFixtures.SERVER_TS))
                .andExpect(
                        jsonPath("$.clockOffsetMs")
                                .value(SyncClockContractFixtures.CLOCK_OFFSET_MS))
                .andExpect(jsonPath("$.clockSyncedAt").isNotEmpty())
                .andExpect(
                        jsonPath("$.maxAllowedSkewMs")
                                .value(SyncClockContractFixtures.MAX_ALLOWED_SKEW_MS));
    }

    @Test
    @WithMockAccount(
            channel = Channel.APP,
            accountType = AccountType.TEAM,
            organizationType = OrganizationType.MISSING_TEAM,
            policePhoneId = SyncClockContractFixtures.ASSIGNED_POLICE_PHONE_ID)
    @DisplayName("POST /api/sync/clock는 clock skew 초과 시 409 clock_skew_exceeded를 반환한다")
    void post_sync_clock_rejects_clock_skew_exceeded() throws Exception {
        mockMvc.perform(
                        post("/api/sync/clock")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("Authorization", "Bearer test-token")
                                .header(
                                        SyncClockContractFixtures.POLICE_PHONE_HEADER,
                                        SyncClockContractFixtures.ASSIGNED_POLICE_PHONE_ID)
                                .content(SyncClockContractFixtures.skewedRequestBody()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("clock_skew_exceeded"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"clientTs\": \"2026-04-28T09:00:40+09:00\"}",
                "{\"incidentId\": \"b5fdbad6-57ce-4d64-a6f2-82b1d3e16699\"}",
                "{\"incidentId\": \"b5fdbad6-57ce-4d64-a6f2-82b1d3e16699\", \"clientTs\": \"\"}",
                "{\"incidentId\": \"b5fdbad6-57ce-4d64-a6f2-82b1d3e16699\", \"clientTs\": \"오늘\"}"
            })
    @WithMockAccount(policePhoneId = SyncClockContractFixtures.ASSIGNED_POLICE_PHONE_ID)
    @DisplayName("사건 ID나 시각이 빠졌거나 시각 형식이 틀린 시각 보정 요청은 400으로 거절된다")
    void sync_clock_with_invalid_input_returns_bad_request(String body) throws Exception {
        mockMvc.perform(
                        post("/api/sync/clock")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header(
                                        SyncClockContractFixtures.POLICE_PHONE_HEADER,
                                        SyncClockContractFixtures.ASSIGNED_POLICE_PHONE_ID)
                                .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockAccount(
            channel = Channel.WEB,
            accountType = AccountType.COMMAND,
            organizationType = OrganizationType.POLICE_SUBSTATION,
            roles = Role.FIELD_COMMANDER)
    @DisplayName("POST /api/sync/clock는 WEB channel 요청을 channel_not_allowed로 거부한다")
    void post_sync_clock_rejects_web_channel() throws Exception {
        mockMvc.perform(
                        post("/api/sync/clock")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(SyncClockContractFixtures.requestBody()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("channel_not_allowed"));
    }

    @Test
    @WithMockAccount(
            channel = Channel.APP,
            accountType = AccountType.TEAM,
            organizationType = OrganizationType.MISSING_TEAM)
    @DisplayName("POST /api/sync/clock는 APP PolicePhone 식별자가 없으면 police_phone_required로 거부한다")
    void post_sync_clock_rejects_when_police_phone_missing() throws Exception {
        mockMvc.perform(
                        post("/api/sync/clock")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(SyncClockContractFixtures.requestBody()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("police_phone_required"));
    }

    @Test
    @WithMockAccount(policePhoneId = SyncClockContractFixtures.ASSIGNED_POLICE_PHONE_ID)
    @DisplayName("업무폰 ID 헤더가 없는 시각 보정 요청은 police_phone_required만 담은 400으로 거절된다")
    void sync_clock_without_police_phone_header_returns_bad_request() throws Exception {
        mockMvc.perform(
                        post("/api/sync/clock")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(SyncClockContractFixtures.requestBody()))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("{\"error\":\"police_phone_required\"}"));
    }

    @Test
    @WithMockAccount(
            channel = Channel.APP,
            accountType = AccountType.TEAM,
            organizationType = OrganizationType.MISSING_TEAM,
            policePhoneId = SyncClockContractFixtures.UNREGISTERED_POLICE_PHONE_ID)
    @DisplayName("POST /api/sync/clock는 등록 기록이 없는 업무폰 ID도 허용한다")
    void post_sync_clock_accepts_unregistered_police_phone() throws Exception {
        mockMvc.perform(
                        post("/api/sync/clock")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header(
                                        SyncClockContractFixtures.POLICE_PHONE_HEADER,
                                        SyncClockContractFixtures.UNREGISTERED_POLICE_PHONE_ID)
                                .content(SyncClockContractFixtures.requestBody()))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.clockOffsetMs")
                                .value(SyncClockContractFixtures.CLOCK_OFFSET_MS));
    }

    @Test
    @WithMockAccount(
            channel = Channel.APP,
            accountType = AccountType.TEAM,
            organizationType = OrganizationType.MISSING_TEAM,
            policePhoneId = SyncClockContractFixtures.UNASSIGNED_POLICE_PHONE_ID)
    @DisplayName("POST /api/sync/clock는 등록된 PolicePhone이면 계정 소유와 무관하게 허용한다")
    void post_sync_clock_accepts_registered_phone_without_account_ownership() throws Exception {
        mockMvc.perform(
                        post("/api/sync/clock")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header(
                                        SyncClockContractFixtures.POLICE_PHONE_HEADER,
                                        SyncClockContractFixtures.UNASSIGNED_POLICE_PHONE_ID)
                                .content(SyncClockContractFixtures.requestBody()))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.clockOffsetMs")
                                .value(SyncClockContractFixtures.CLOCK_OFFSET_MS));
    }
}
