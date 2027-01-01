package com.surimap.app.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.surimap.app.service.map.AppMapRevisionQueryService;
import com.surimap.app.service.map.response.AppMapRevisionServiceResponse;
import com.surimap.app.service.map.response.AppMapRevisionServiceResponse.SourceRevision;
import com.surimap.common.auth.Channel;
import com.surimap.common.auth.Role;
import com.surimap.global.auth.IncidentAccessPort;
import com.surimap.retention.purge.LocationAccessRecorder;
import com.surimap.support.auth.WithMockAccount;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DisplayName("APP map revision API contract")
class AppMapRevisionApiContractTest {

    private static final UUID INCIDENT_ID = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaa5171");
    private static final UUID OP_ID = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbb5171");
    private static final UUID ACCOUNT_ID = UUID.fromString("dddddddd-dddd-4ddd-8ddd-dddddddd5171");
    private static final UUID POLICE_PHONE_ID =
            UUID.fromString("eeeeeeee-eeee-4eee-8eee-eeeeeeee5171");

    @Autowired private MockMvc mockMvc;

    @MockitoBean private IncidentAccessPort incidentAccessPort;
    @MockitoBean private LocationAccessRecorder locationAccessRecorder;
    @MockitoBean private AppMapRevisionQueryService service;

    @Test
    @WithMockAccount(
            channel = Channel.APP,
            accountId = "dddddddd-dddd-4ddd-8ddd-dddddddd5171",
            policePhoneId = "eeeeeeee-eeee-4eee-8eee-eeeeeeee5171",
            roles = Role.MEMBER)
    @DisplayName("APP GET /api/incidents/{incidentId}/map-revisions는 지도 source revision 목록을 반환한다")
    void appCanReadMapSourceRevisions() throws Exception {
        when(service.revisions(INCIDENT_ID, OP_ID, ACCOUNT_ID))
                .thenReturn(
                        AppMapRevisionServiceResponse.builder()
                                .incidentId(INCIDENT_ID)
                                .opId(OP_ID)
                                .currentOpId(OP_ID)
                                .sources(
                                        List.of(
                                                SourceRevision.builder()
                                                        .source("incident_detail")
                                                        .revision("1:1:1000:incident")
                                                        .build(),
                                                SourceRevision.builder()
                                                        .source("search_paths")
                                                        .revision("2:7:2000:paths")
                                                        .build()))
                                .build());

        mockMvc.perform(
                        get("/api/incidents/{incidentId}/map-revisions", INCIDENT_ID)
                                .param("opId", OP_ID.toString())
                                .param("policePhoneId", POLICE_PHONE_ID.toString())
                                .header("Authorization", "Bearer app-map-revisions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incidentId").value(INCIDENT_ID.toString()))
                .andExpect(jsonPath("$.opId").value(OP_ID.toString()))
                .andExpect(jsonPath("$.currentOpId").value(OP_ID.toString()))
                .andExpect(jsonPath("$.sources[0].source").value("incident_detail"))
                .andExpect(jsonPath("$.sources[0].revision").value("1:1:1000:incident"))
                .andExpect(jsonPath("$.sources[1].source").value("search_paths"));

        verify(incidentAccessPort).checkAccess(any(), eq(INCIDENT_ID));
        verify(service).revisions(INCIDENT_ID, OP_ID, ACCOUNT_ID);
        verify(locationAccessRecorder)
                .record(
                        eq(ACCOUNT_ID),
                        eq(INCIDENT_ID),
                        eq(POLICE_PHONE_ID),
                        eq("APP"),
                        eq("MAP_REVISION_READ"),
                        any(Instant.class));
    }

    @Test
    @DisplayName("search_area 색상 토큰 변경은 앱 지도 캐시 revision을 갱신한다")
    void searchAreaColorTokenParticipatesInMapRevisionFingerprint() throws Exception {
        String mapperXml =
                Files.readString(Path.of("src/main/resources/mapper/app/AppMapRevisionMapper.xml"));

        assertThat(mapperXml).contains("area.color_token");
        assertThat(mapperXml)
                .contains(
                        "CONCAT_WS('|', area.id::TEXT, area.status, area.version::TEXT, area.color_token) AS fingerprint");
    }
}
