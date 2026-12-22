package com.surimap.api.controller.path;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.surimap.api.service.path.SearchPathService;
import com.surimap.api.service.path.request.SearchPathQueryServiceRequest;
import com.surimap.api.service.path.response.SearchPathQueryRowServiceResponse;
import com.surimap.api.service.path.response.SearchPathQueryServiceResponse;
import com.surimap.config.GuardConfig;
import com.surimap.domain.path.SearchPathStatus;
import com.surimap.support.auth.GuardPortTestStubs;
import com.surimap.support.auth.WithMockAccount;
import java.time.Instant;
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

@WebMvcTest(SearchPathController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({SearchPathExceptionHandler.class, GuardConfig.class, GuardPortTestStubs.class})
class SearchPathControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private SearchPathService searchPathService;

    @Test
    @WithMockAccount(accountId = "30000000-0000-0000-0000-000000000001")
    @DisplayName("GET /api/search-paths returns filtered paths")
    void getContract() throws Exception {
        UUID incidentId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID opId = UUID.fromString("70000000-0000-0000-0000-000000000001");
        UUID policePhoneId = UUID.fromString("50000000-0000-0000-0000-000000000001");
        UUID accountId = UUID.fromString("30000000-0000-0000-0000-000000000001");
        UUID pathId = UUID.fromString("81000000-0000-0000-0000-000000000001");
        Instant startedAt = Instant.parse("2026-05-18T04:53:12.331Z");
        when(searchPathService.queryWithIncidentAccess(any(SearchPathQueryServiceRequest.class)))
                .thenReturn(
                        SearchPathQueryServiceResponse.builder()
                                .paths(
                                        List.of(
                                                SearchPathQueryRowServiceResponse.builder()
                                                        .id(pathId)
                                                        .incidentId(incidentId)
                                                        .opId(opId)
                                                        .accountId(accountId)
                                                        .status(SearchPathStatus.RECORDING)
                                                        .startedAt(startedAt)
                                                        .version(2L)
                                                        .geometry(List.of(List.of(126.913, 35.162)))
                                                        .segments(List.of())
                                                        .excludedPoints(List.of())
                                                        .build()))
                                .build());

        mockMvc.perform(
                        get("/api/search-paths")
                                .param("incidentId", incidentId.toString())
                                .param("opId", opId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths[0].id", is(pathId.toString())))
                .andExpect(jsonPath("$.paths[0].incidentId", is(incidentId.toString())))
                .andExpect(jsonPath("$.paths[0].opId", is(opId.toString())))
                .andExpect(jsonPath("$.paths[0].policePhoneId").doesNotExist())
                .andExpect(jsonPath("$.paths[0].accountId", is(accountId.toString())))
                .andExpect(jsonPath("$.paths[0].startedAt", is("2026-05-18T04:53:12.331Z")))
                .andExpect(jsonPath("$.paths[0].geometry.type", is("LineString")))
                .andExpect(jsonPath("$.paths[0].geometry.coordinates[0][0]", is(126.913)))
                .andExpect(jsonPath("$.paths[0].geometry.coordinates[0][1]", is(35.162)));

        verify(searchPathService)
                .queryWithIncidentAccess(
                        argThat(
                                request ->
                                        incidentId.equals(request.getIncidentId())
                                                && opId.equals(request.getOpId())
                                                && request.getAccountId() == null
                                                && accountId
                                                        .toString()
                                                        .equals(
                                                                request.getAuthentication()
                                                                        .getAccountId())));
    }
}
