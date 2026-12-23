package com.surimap.app.controller.offlinepackage.response;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.surimap.app.service.offlinepackage.response.OfflinePackageManifestServiceResponse;
import com.surimap.app.service.offlinepackage.response.OfflinePackageManifestServiceResponse.AssignedArea;
import com.surimap.app.service.offlinepackage.response.OfflinePackageManifestServiceResponse.IncidentMetadata;
import com.surimap.app.service.offlinepackage.response.OfflinePackageManifestServiceResponse.InitialMarker;
import com.surimap.app.service.offlinepackage.response.OfflinePackageManifestServiceResponse.MapAssetItem;
import com.surimap.app.service.offlinepackage.response.OfflinePackageManifestServiceResponse.MissingPerson;
import com.surimap.app.service.offlinepackage.response.OfflinePackageManifestServiceResponse.OperationalPeriod;
import com.surimap.app.service.offlinepackage.response.OfflinePackageManifestServiceResponse.OverallSearchArea;
import com.surimap.app.service.offlinepackage.response.OfflinePackageManifestServiceResponse.PackageItem;
import com.surimap.app.service.offlinepackage.response.OfflinePackageManifestServiceResponse.TileItem;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

class OfflinePackageManifestResponseTest {

    private static final ObjectMapper OBJECT_MAPPER =
            Jackson2ObjectMapperBuilder.json()
                    .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                    .build();

    @Test
    @DisplayName("Service 응답의 모든 값이 manifest 공개 응답 필드에 그대로 담긴다")
    void from_serviceResponse_keepsPublicFields() throws Exception {
        // given: 모든 항목이 채워진 Service 응답이다.
        OfflinePackageManifestServiceResponse serviceResponse =
                OfflinePackageManifestServiceResponse.builder()
                        .manifestId("manifest-1")
                        .incidentId("incident-1")
                        .manifestVersion(3)
                        .expiresAt(OffsetDateTime.parse("2026-12-23T06:00:00Z"))
                        .packageHash("sha256:package")
                        .incident(
                                IncidentMetadata.builder()
                                        .incidentId("incident-1")
                                        .status("OPEN")
                                        .packageContext("CURRENT")
                                        .sourceFixture("source-1")
                                        .build())
                        .missingPerson(
                                MissingPerson.builder()
                                        .incidentId("incident-1")
                                        .displayName("가상 실종자")
                                        .photoObjectKey("photo-key")
                                        .appearanceText("파란 점퍼")
                                        .lastSeenLocationText("역 앞")
                                        .lastSeenAt(OffsetDateTime.parse("2026-12-22T01:00:00Z"))
                                        .build())
                        .operationalPeriods(
                                List.of(
                                        OperationalPeriod.builder()
                                                .opId("op-1")
                                                .incidentId("incident-1")
                                                .sequenceNumber(2)
                                                .status("ACTIVE")
                                                .version(4)
                                                .build()))
                        .assignedAreas(
                                List.of(
                                        AssignedArea.builder()
                                                .areaId("area-1")
                                                .incidentId("incident-1")
                                                .opId("op-1")
                                                .status("ACTIVE")
                                                .version(5)
                                                .build()))
                        .initialMarkers(
                                List.of(
                                        InitialMarker.builder()
                                                .markerId("marker-1")
                                                .incidentId("incident-1")
                                                .opId("op-1")
                                                .coordinate(
                                                        List.of(
                                                                new BigDecimal("126.9"),
                                                                new BigDecimal("35.1")))
                                                .status("CONFIRMED")
                                                .build()))
                        .overallSearchArea(
                                OverallSearchArea.builder()
                                        .areaId("overall-1")
                                        .incidentId("incident-1")
                                        .areaLevel("OVERALL")
                                        .status("ACTIVE")
                                        .overallAreaHash("overall-hash")
                                        .polygon(
                                                List.of(
                                                        List.of(
                                                                new BigDecimal("126.8"),
                                                                new BigDecimal("35.2"))))
                                        .build())
                        .tileItems(
                                List.of(
                                        TileItem.builder()
                                                .itemKey("tile-1")
                                                .styleId("osm-local")
                                                .z(16)
                                                .x(55870)
                                                .y(25920)
                                                .url("local://tiles/1")
                                                .checksum("sha256:tile")
                                                .bytes(100)
                                                .build()))
                        .packageItems(
                                List.of(
                                        PackageItem.builder()
                                                .itemKey("package-1")
                                                .itemType("TILE")
                                                .sourceVersion(6)
                                                .sourceHash("sha256:item")
                                                .build()))
                        .mapAssetItems(
                                List.of(
                                        MapAssetItem.builder()
                                                .itemKey("glyph-1")
                                                .itemType("GLYPH")
                                                .url("/tiles/fonts/1")
                                                .checksum("sha256:glyph")
                                                .bytes(7)
                                                .build()))
                        .build();

        // when: HTTP 응답으로 바꿔 JSON으로 쓴다.
        String json =
                OBJECT_MAPPER.writeValueAsString(
                        OfflinePackageManifestResponse.from(serviceResponse));

        // then: 공개 응답 필드의 이름, 순서, 값이 모두 같다.
        assertThat(json)
                .isEqualTo(
                        OBJECT_MAPPER
                                .readTree(
                                        """
                {
                  "manifestId": "manifest-1",
                  "incidentId": "incident-1",
                  "manifestVersion": 3,
                  "expiresAt": "2026-12-23T06:00:00Z",
                  "packageHash": "sha256:package",
                  "incident": {
                    "incidentId": "incident-1",
                    "status": "OPEN",
                    "packageContext": "CURRENT",
                    "sourceFixture": "source-1"
                  },
                  "missingPerson": {
                    "incidentId": "incident-1",
                    "displayName": "가상 실종자",
                    "photoObjectKey": "photo-key",
                    "appearanceText": "파란 점퍼",
                    "lastSeenLocationText": "역 앞",
                    "lastSeenAt": "2026-12-22T01:00:00Z"
                  },
                  "operationalPeriods": [
                    {
                      "opId": "op-1",
                      "incidentId": "incident-1",
                      "sequenceNumber": 2,
                      "status": "ACTIVE",
                      "version": 4
                    }
                  ],
                  "assignedAreas": [
                    {
                      "areaId": "area-1",
                      "incidentId": "incident-1",
                      "opId": "op-1",
                      "status": "ACTIVE",
                      "version": 5
                    }
                  ],
                  "initialMarkers": [
                    {
                      "markerId": "marker-1",
                      "incidentId": "incident-1",
                      "opId": "op-1",
                      "coordinate": [126.9, 35.1],
                      "status": "CONFIRMED"
                    }
                  ],
                  "overallSearchArea": {
                    "areaId": "overall-1",
                    "incidentId": "incident-1",
                    "areaLevel": "OVERALL",
                    "status": "ACTIVE",
                    "overallAreaHash": "overall-hash",
                    "polygon": [[126.8, 35.2]]
                  },
                  "tileItems": [
                    {
                      "itemKey": "tile-1",
                      "styleId": "osm-local",
                      "z": 16,
                      "x": 55870,
                      "y": 25920,
                      "url": "local://tiles/1",
                      "checksum": "sha256:tile",
                      "bytes": 100
                    }
                  ],
                  "packageItems": [
                    {
                      "itemKey": "package-1",
                      "itemType": "TILE",
                      "sourceVersion": 6,
                      "sourceHash": "sha256:item"
                    }
                  ],
                  "mapAssetItems": [
                    {
                      "itemKey": "glyph-1",
                      "itemType": "GLYPH",
                      "url": "/tiles/fonts/1",
                      "checksum": "sha256:glyph",
                      "bytes": 7
                    }
                  ]
                }
                """)
                                .toString());
    }

    @Test
    @DisplayName("실종자가 없는 Service 응답은 missingPerson이 null인 manifest로 바뀐다")
    void from_withoutMissingPerson_keepsNull() {
        // given: 실종자와 목록 항목이 없는 Service 응답이다.
        OfflinePackageManifestServiceResponse serviceResponse =
                OfflinePackageManifestServiceResponse.builder()
                        .incident(IncidentMetadata.builder().build())
                        .operationalPeriods(List.of())
                        .assignedAreas(List.of())
                        .initialMarkers(List.of())
                        .overallSearchArea(OverallSearchArea.builder().build())
                        .tileItems(List.of())
                        .packageItems(List.of())
                        .mapAssetItems(List.of())
                        .build();

        // when: HTTP 응답으로 바꿔 JSON으로 쓴다.
        JsonNode json =
                OBJECT_MAPPER.valueToTree(OfflinePackageManifestResponse.from(serviceResponse));

        // then: missingPerson 필드는 빠지지 않고 null로 남는다.
        assertThat(json.has("missingPerson")).isTrue();
        assertThat(json.get("missingPerson").isNull()).isTrue();
    }
}
