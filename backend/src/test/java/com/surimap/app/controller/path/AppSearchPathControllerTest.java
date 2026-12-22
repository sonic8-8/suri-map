package com.surimap.app.controller.path;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.surimap.app.service.path.AppSearchPathService;
import com.surimap.app.service.path.request.SearchPathStartServiceRequest;
import com.surimap.app.service.path.response.SearchPathPointsAppendServiceResponse;
import com.surimap.app.service.path.response.SearchPathSegmentServiceResponse;
import com.surimap.app.service.path.response.SearchPathStartServiceResponse;
import com.surimap.app.service.path.response.SearchPathStatusUpdateServiceResponse;
import com.surimap.common.auth.Channel;
import com.surimap.config.GuardConfig;
import com.surimap.domain.path.MovementType;
import com.surimap.domain.path.MovementTypeSource;
import com.surimap.domain.path.SearchPathStatus;
import com.surimap.domain.path.exception.SearchPathGuardException;
import com.surimap.support.auth.GuardPortTestStubs;
import com.surimap.support.auth.WithMockAccount;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AppSearchPathController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({PathExceptionHandler.class, GuardConfig.class, GuardPortTestStubs.class})
@WithMockAccount(
        accountId = "30000000-0000-0000-0000-000000000001",
        policePhoneId = "50000000-0000-0000-0000-000000000001")
@DisplayName("AppSearchPath controller")
class AppSearchPathControllerTest {

    private static final UUID INCIDENT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID OP_ID = UUID.fromString("70000000-0000-0000-0000-000000000001");
    private static final UUID ACCOUNT_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID POLICE_PHONE_ID =
            UUID.fromString("50000000-0000-0000-0000-000000000001");
    private static final UUID SEARCH_PATH_ID =
            UUID.fromString("81000000-0000-0000-0000-000000000001");

    @Autowired private MockMvc mockMvc;

    @MockitoBean private AppSearchPathService appSearchPathService;

    @Test
    @DisplayName("POST /api/search-paths returns 201 and lifecycle response shape")
    void start_path_contract() throws Exception {
        when(appSearchPathService.start(
                        org.mockito.ArgumentMatchers.any(SearchPathStartServiceRequest.class)))
                .thenReturn(startResponse(SearchPathStatus.RECORDING, 1L));

        mockMvc.perform(
                        post("/api/search-paths")
                                .header("X-PolicePhone-Id", POLICE_PHONE_ID.toString())
                                .header("Idempotency-Key", "idem-path-start-001")
                                .contentType("application/json")
                                .content(
                                        """
                    {
                      "incidentId": "10000000-0000-0000-0000-000000000001",
                      "opId": "70000000-0000-0000-0000-000000000001",
                      "searchPathId": "81000000-0000-0000-0000-000000000001",
                      "clientTs": "2026-04-28T09:00:00+09:00",
                      "clockOffsetMs": 0
                    }
                    """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id", is(SEARCH_PATH_ID.toString())))
                .andExpect(jsonPath("$.incidentId", is(INCIDENT_ID.toString())))
                .andExpect(jsonPath("$.opId", is(OP_ID.toString())))
                .andExpect(jsonPath("$.policePhoneId").doesNotExist())
                .andExpect(jsonPath("$.accountId", is(ACCOUNT_ID.toString())))
                .andExpect(jsonPath("$.version", is(1)))
                .andExpect(jsonPath("$.status", is("RECORDING")));

        verify(appSearchPathService)
                .start(
                        argThat(
                                (SearchPathStartServiceRequest request) ->
                                        SEARCH_PATH_ID.equals(request.getSearchPathId())
                                                && ACCOUNT_ID.equals(request.getAccountId())));
    }

    @Test
    @WithMockAccount(accountId = "30000000-0000-0000-0000-000000000099", channel = Channel.WEB)
    @DisplayName("WEB POST /api/search-paths는 channel_not_allowed로 거부한다")
    void web_start_path_is_rejected_with_channel_not_allowed() throws Exception {
        mockMvc.perform(
                        post("/api/search-paths")
                                .header("X-PolicePhone-Id", POLICE_PHONE_ID.toString())
                                .header("Idempotency-Key", "idem-web-path-start-001")
                                .contentType("application/json")
                                .content(
                                        """
                    {
                      "incidentId": "10000000-0000-0000-0000-000000000001",
                      "opId": "70000000-0000-0000-0000-000000000001",
                      "searchPathId": "81000000-0000-0000-0000-000000000001",
                      "clientTs": "2026-04-28T09:00:00+09:00",
                      "clockOffsetMs": 0
                    }
                    """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error", is("channel_not_allowed")));

        verifyNoInteractions(appSearchPathService);
    }

    @Test
    @DisplayName("PATCH /api/search-paths/{searchPathId} action END returns 200")
    void end_path_contract() throws Exception {
        when(appSearchPathService.updateStatus(org.mockito.ArgumentMatchers.any()))
                .thenReturn(statusUpdateResponse(SearchPathStatus.ENDED, 2L));

        mockMvc.perform(
                        patch("/api/search-paths/{searchPathId}", SEARCH_PATH_ID)
                                .header("X-PolicePhone-Id", POLICE_PHONE_ID.toString())
                                .header("Idempotency-Key", "idem-path-end-001")
                                .contentType("application/json")
                                .content(
                                        """
                    {
                      "action": "END",
                      "clientTs": "2026-04-28T09:10:00+09:00",
                      "clockOffsetMs": 0
                    }
                    """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(SEARCH_PATH_ID.toString())))
                .andExpect(jsonPath("$.version", is(2)))
                .andExpect(jsonPath("$.status", is("ENDED")));

        verify(appSearchPathService)
                .updateStatus(
                        argThat(
                                request ->
                                        SEARCH_PATH_ID.equals(request.getSearchPathId())
                                                && ACCOUNT_ID.equals(request.getAccountId())
                                                && "idem-path-end-001"
                                                        .equals(request.getIdempotencyKey())));
    }

    @Test
    @DisplayName("PATCH /api/search-paths/{searchPathId} action PAUSE returns 200")
    void pause_path_contract() throws Exception {
        when(appSearchPathService.updateStatus(org.mockito.ArgumentMatchers.any()))
                .thenReturn(statusUpdateResponse(SearchPathStatus.PAUSED, 2L));

        mockMvc.perform(
                        patch("/api/search-paths/{searchPathId}", SEARCH_PATH_ID)
                                .header("X-PolicePhone-Id", POLICE_PHONE_ID.toString())
                                .header("Idempotency-Key", "idem-path-pause-001")
                                .contentType("application/json")
                                .content(
                                        """
                    {
                      "action": "PAUSE",
                      "clientTs": "2026-04-28T09:05:00+09:00",
                      "clockOffsetMs": 0
                    }
                    """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(SEARCH_PATH_ID.toString())))
                .andExpect(jsonPath("$.version", is(2)))
                .andExpect(jsonPath("$.status", is("PAUSED")));
    }

    @Test
    @DisplayName("PATCH /api/search-paths/{searchPathId} action RESUME returns 200")
    void resume_path_contract() throws Exception {
        when(appSearchPathService.updateStatus(org.mockito.ArgumentMatchers.any()))
                .thenReturn(statusUpdateResponse(SearchPathStatus.RECORDING, 3L));

        mockMvc.perform(
                        patch("/api/search-paths/{searchPathId}", SEARCH_PATH_ID)
                                .header("X-PolicePhone-Id", POLICE_PHONE_ID.toString())
                                .header("Idempotency-Key", "idem-path-resume-001")
                                .contentType("application/json")
                                .content(
                                        """
                    {
                      "action": "RESUME",
                      "clientTs": "2026-04-28T09:06:00+09:00",
                      "clockOffsetMs": 0
                    }
                    """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(SEARCH_PATH_ID.toString())))
                .andExpect(jsonPath("$.version", is(3)))
                .andExpect(jsonPath("$.status", is("RECORDING")));
    }

    @Test
    @DisplayName("업무폰 ID 헤더 없이도 수색 경로를 시작할 수 있다")
    void start_path_without_police_phone_header() throws Exception {
        when(appSearchPathService.start(
                        org.mockito.ArgumentMatchers.any(SearchPathStartServiceRequest.class)))
                .thenReturn(startResponse(SearchPathStatus.RECORDING, 1L));

        mockMvc.perform(
                        post("/api/search-paths")
                                .header("Idempotency-Key", "idem-path-start-001")
                                .contentType("application/json")
                                .content(
                                        """
                    {
                      "incidentId": "10000000-0000-0000-0000-000000000001",
                      "opId": "70000000-0000-0000-0000-000000000001",
                      "clientTs": "2026-04-28T09:00:00+09:00"
                    }
                    """))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("unsupported action returns write_conflict")
    void unsupported_patch_action() throws Exception {
        mockMvc.perform(
                        patch("/api/search-paths/{searchPathId}", SEARCH_PATH_ID)
                                .header("X-PolicePhone-Id", POLICE_PHONE_ID.toString())
                                .header("Idempotency-Key", "idem-path-end-001")
                                .contentType("application/json")
                                .content(
                                        """
                    {
                      "action": "HOLD",
                      "clientTs": "2026-04-28T09:10:00+09:00"
                    }
                    """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("write_conflict")));
    }

    @Test
    @DisplayName("업무폰 ID 헤더 없이도 수색 경로 상태를 바꿀 수 있다")
    void update_path_without_police_phone_header() throws Exception {
        when(appSearchPathService.updateStatus(org.mockito.ArgumentMatchers.any()))
                .thenReturn(statusUpdateResponse(SearchPathStatus.ENDED, 2L));

        mockMvc.perform(
                        patch("/api/search-paths/{searchPathId}", SEARCH_PATH_ID)
                                .header("Idempotency-Key", "idem-path-end-001")
                                .contentType("application/json")
                                .content(
                                        """
                    {
                      "action": "END",
                      "clientTs": "2026-04-28T09:10:00+09:00"
                    }
                    """))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("service op_required is mapped to 409")
    void op_required_is_conflict() throws Exception {
        when(appSearchPathService.start(
                        org.mockito.ArgumentMatchers.any(SearchPathStartServiceRequest.class)))
                .thenThrow(new SearchPathGuardException("op_required"));

        mockMvc.perform(
                        post("/api/search-paths")
                                .header("X-PolicePhone-Id", POLICE_PHONE_ID.toString())
                                .header("Idempotency-Key", "idem-path-start-002")
                                .contentType("application/json")
                                .content(
                                        """
                    {
                      "incidentId": "10000000-0000-0000-0000-000000000001",
                      "opId": "70000000-0000-0000-0000-000000000001",
                      "clientTs": "2026-04-28T09:00:00+09:00"
                    }
                    """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("op_required")));
    }

    @Test
    @WithMockAccount(
            accountId = "30000000-0000-0000-0000-000000000001",
            policePhoneId = "50000000-0000-0000-0000-000000000001")
    @DisplayName("POST /api/search-paths/batch returns 200 with append response")
    void appendBatchContract() throws Exception {
        UUID pathId = UUID.fromString("81000000-0000-0000-0000-000000000001");
        UUID dutyShiftId = UUID.fromString("60000000-0000-0000-0000-000000000001");
        UUID opId = UUID.fromString("70000000-0000-0000-0000-000000000001");
        UUID policePhoneId = UUID.fromString("50000000-0000-0000-0000-000000000001");
        UUID accountId = UUID.fromString("30000000-0000-0000-0000-000000000001");
        when(appSearchPathService.appendPoints(any()))
                .thenReturn(
                        SearchPathPointsAppendServiceResponse.builder()
                                .id(pathId)
                                .dutyShiftId(dutyShiftId)
                                .opId(opId)
                                .accountId(accountId)
                                .acceptedPointCount(2)
                                .excludedPointCount(0)
                                .excludedPoints(List.of())
                                .segments(
                                        List.of(
                                                SearchPathSegmentServiceResponse.builder()
                                                        .id("71000000-0000-0000-0000-000000000001")
                                                        .movementType(MovementType.VEHICLE)
                                                        .movementTypeSource(MovementTypeSource.AUTO)
                                                        .startIndex(0)
                                                        .endIndex(1)
                                                        .startPointId("p1")
                                                        .endPointId("p2")
                                                        .build()))
                                .version(2L)
                                .status(SearchPathStatus.RECORDING)
                                .build());

        mockMvc.perform(
                        post("/api/search-paths/batch")
                                .header("X-PolicePhone-Id", policePhoneId)
                                .header("Idempotency-Key", "idem-path-batch-contract")
                                .contentType("application/json")
                                .content(
                                        """
                    {
                      "incidentId":"10000000-0000-0000-0000-000000000001",
                      "opId":"70000000-0000-0000-0000-000000000001",
                      "pathId":"81000000-0000-0000-0000-000000000001",
                      "points":[
                        {"pointId":"p1","lon":126.913000,"lat":35.162000,"speedMps":3.0,"horizontalAccuracyM":5,"clientTs":"2026-04-28T09:00:00+09:00","locationProvider":"gps","elapsedRealtimeNanos":12000000000},
                        {"pointId":"p2","lon":126.914000,"lat":35.163000,"speedMps":3.1,"horizontalAccuracyM":5,"clientTs":"2026-04-28T09:00:05+09:00","locationProvider":"network","elapsedRealtimeNanos":17000000000}
                      ]
                    }
                    """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(pathId.toString())))
                .andExpect(jsonPath("$.dutyShiftId", is(dutyShiftId.toString())))
                .andExpect(jsonPath("$.opId", is(opId.toString())))
                .andExpect(jsonPath("$.policePhoneId").doesNotExist())
                .andExpect(jsonPath("$.accountId", is(accountId.toString())))
                .andExpect(jsonPath("$.acceptedPointCount", is(2)))
                .andExpect(jsonPath("$.geometry").doesNotExist())
                .andExpect(jsonPath("$.version", is(2)))
                .andExpect(jsonPath("$.status", is("RECORDING")));

        verify(appSearchPathService)
                .appendPoints(
                        argThat(
                                request ->
                                        pathId.equals(request.getPathId())
                                                && opId.equals(request.getOpId())
                                                && accountId.equals(request.getAccountId())
                                                && "idem-path-batch-contract"
                                                        .equals(request.getIdempotencyKey())
                                                && request.getPoints().size() == 2
                                                && "gps"
                                                        .equals(
                                                                request.getPoints()
                                                                        .get(0)
                                                                        .getLocationProvider())
                                                && Long.valueOf(12_000_000_000L)
                                                        .equals(
                                                                request.getPoints()
                                                                        .get(0)
                                                                        .getElapsedRealtimeNanos())));
    }

    @Test
    @WithMockAccount(accountId = "30000000-0000-0000-0000-000000000099", channel = Channel.WEB)
    @DisplayName("WEB POST /api/search-paths/batch는 channel_not_allowed로 거부한다")
    void appendBatchWebChannelRejected() throws Exception {
        UUID policePhoneId = UUID.fromString("50000000-0000-0000-0000-000000000001");

        mockMvc.perform(
                        post("/api/search-paths/batch")
                                .header("X-PolicePhone-Id", policePhoneId)
                                .header("Idempotency-Key", "idem-web-path-batch-contract")
                                .contentType("application/json")
                                .content(
                                        """
                    {
                      "incidentId":"10000000-0000-0000-0000-000000000001",
                      "opId":"70000000-0000-0000-0000-000000000001",
                      "pathId":"81000000-0000-0000-0000-000000000001",
                      "points":[
                        {"pointId":"p1","lon":126.913000,"lat":35.162000,"speedMps":3.0,"horizontalAccuracyM":5,"clientTs":"2026-04-28T09:00:00+09:00"},
                        {"pointId":"p2","lon":126.914000,"lat":35.163000,"speedMps":3.1,"horizontalAccuracyM":5,"clientTs":"2026-04-28T09:00:05+09:00"}
                      ]
                    }
                    """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error", is("channel_not_allowed")));

        verifyNoInteractions(appSearchPathService);
    }

    @Test
    @WithMockAccount(
            accountId = "30000000-0000-0000-0000-000000000001",
            policePhoneId = "50000000-0000-0000-0000-000000000001")
    @DisplayName("POST /api/search-paths/batch missing Idempotency-Key returns write_conflict")
    void appendBatchRequiresIdempotencyKey() throws Exception {
        UUID policePhoneId = UUID.fromString("50000000-0000-0000-0000-000000000001");

        mockMvc.perform(
                        post("/api/search-paths/batch")
                                .header("X-PolicePhone-Id", policePhoneId)
                                .contentType("application/json")
                                .content(
                                        """
                    {
                      "incidentId":"10000000-0000-0000-0000-000000000001",
                      "opId":"70000000-0000-0000-0000-000000000001",
                      "pathId":"81000000-0000-0000-0000-000000000001",
                      "points":[
                        {"pointId":"p1","lon":126.913000,"lat":35.162000,"speedMps":3.0,"horizontalAccuracyM":5,"clientTs":"2026-04-28T09:00:00+09:00"}
                      ]
                    }
                    """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", is("write_conflict")));
    }

    private static SearchPathStartServiceResponse startResponse(
            SearchPathStatus status, long version) {
        return SearchPathStartServiceResponse.builder()
                .id(SEARCH_PATH_ID)
                .incidentId(INCIDENT_ID)
                .opId(OP_ID)
                .accountId(ACCOUNT_ID)
                .status(status)
                .version(version)
                .build();
    }

    private static SearchPathStatusUpdateServiceResponse statusUpdateResponse(
            SearchPathStatus status, long version) {
        return SearchPathStatusUpdateServiceResponse.builder()
                .id(SEARCH_PATH_ID)
                .status(status)
                .version(version)
                .build();
    }
}
