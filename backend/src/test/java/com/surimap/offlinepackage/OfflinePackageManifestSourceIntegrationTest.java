package com.surimap.offlinepackage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.surimap.api.service.marker.MarkerService;
import com.surimap.api.service.marker.response.MarkersServiceResponse;
import com.surimap.api.service.marker.response.MarkersServiceResponse.MarkerServiceResponse;
import com.surimap.api.service.searcharea.SearchAreaApiService;
import com.surimap.domain.marker.MarkerSource;
import com.surimap.domain.marker.MarkerStatus;
import com.surimap.domain.marker.MarkerType;
import com.surimap.global.event.EventPublisher;
import com.surimap.incident.domain.IncidentRecord;
import com.surimap.incident.domain.MissingPersonRecord;
import com.surimap.incident.repository.IncidentMapper;
import com.surimap.maparea.geometry.geojson.GeoJsonPolygon;
import com.surimap.maparea.query.OverallSearchAreaResult;
import com.surimap.maparea.query.SearchAreaAssignmentQuery;
import com.surimap.maparea.query.SearchAreaAssignmentRow;
import com.surimap.maparea.query.SearchAreaCollection;
import com.surimap.maparea.query.SearchAreaRow;
import com.surimap.offlinepackage.dto.OfflinePackageManifestResponse;
import com.surimap.offlinepackage.dto.TileBlobResponse;
import com.surimap.offlinepackage.exception.OfflinePackageApiException;
import com.surimap.offlinepackage.service.LocalTileService;
import com.surimap.offlinepackage.service.OfflinePackageService;
import com.surimap.operationalperiod.query.OperationalPeriodQuery;
import com.surimap.operationalperiod.query.OperationalPeriodRow;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = "tileserver.mode=fixture")
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@DisplayName("offline package manifest source integration")
class OfflinePackageManifestSourceIntegrationTest {

    private static final UUID INCIDENT_ID = UUID.fromString("10000000-0000-4000-8000-000000002901");
    private static final UUID OP_ID = UUID.fromString("88888888-0000-4000-8000-000000002901");
    private static final UUID OVERALL_AREA_ID =
            UUID.fromString("bbbbbbbb-0000-4000-8000-000000002901");
    private static final UUID ASSIGNED_AREA_ID =
            UUID.fromString("cccccccc-0000-4000-8000-000000002901");
    private static final UUID MARKER_ID = UUID.fromString("55555555-0000-4000-8000-000000002901");
    private static final UUID APP_MARKER_ID =
            UUID.fromString("55555555-0000-4000-8000-000000002902");
    private static final UUID SOURCE_INCIDENT_ID =
            UUID.fromString("00000000-0000-4000-8000-000000002901");
    private static final UUID ACCOUNT_ID = UUID.fromString("11111111-1111-1111-1111-111111110003");
    private static final Instant NOW = Instant.parse("2026-05-13T00:00:00Z");
    private static final GeometryFactory GEOMETRY_FACTORY = new GeometryFactory();

    @Autowired private OfflinePackageService service;

    @Autowired private LocalTileService localTileService;

    @Autowired private JdbcTemplate jdbcTemplate;

    @MockitoBean private IncidentMapper incidentMapper;

    @MockitoBean private OperationalPeriodQuery operationalPeriodQuery;

    @MockitoBean private SearchAreaApiService searchAreaQuery;

    @MockitoBean private SearchAreaAssignmentQuery assignmentQuery;

    @MockitoBean private MarkerService markerService;

    @MockitoBean private EventPublisher eventHub;

    @BeforeEach
    void reset() {
        jdbcTemplate.update("DELETE FROM offline_package_manifest");
    }

    @Test
    @DisplayName("manifest is generated from committed S1/S2/S5/S8 source rows")
    void manifestIsGeneratedFromCommittedSourceRows() {
        givenSourceRows();
        OffsetDateTime beforeRequest = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);

        OfflinePackageManifestResponse manifest =
                service.manifest(INCIDENT_ID.toString(), ACCOUNT_ID);

        assertThat(manifest.incident().incidentId()).isEqualTo(INCIDENT_ID.toString());
        assertThat(manifest.incident().sourceFixture()).isEqualTo(SOURCE_INCIDENT_ID.toString());
        assertThat(manifest.missingPerson().displayName()).isEqualTo("동적 실종자");
        assertThat(manifest.operationalPeriods())
                .singleElement()
                .satisfies(
                        op -> {
                            assertThat(op.opId()).isEqualTo(OP_ID.toString());
                            assertThat(op.sequenceNumber()).isEqualTo(3);
                            assertThat(op.status()).isEqualTo("ACTIVE");
                        });
        assertThat(manifest.assignedAreas())
                .singleElement()
                .satisfies(
                        area -> {
                            assertThat(area.areaId()).isEqualTo(ASSIGNED_AREA_ID.toString());
                            assertThat(area.opId()).isEqualTo(OP_ID.toString());
                            assertThat(area.version()).isEqualTo(6L);
                        });
        assertThat(manifest.initialMarkers())
                .singleElement()
                .satisfies(
                        marker -> {
                            assertThat(marker.markerId()).isEqualTo(MARKER_ID.toString());
                            assertThat(marker.opId()).isEqualTo(OP_ID.toString());
                            assertThat(marker.coordinate())
                                    .extracting(Object::toString)
                                    .containsExactly("126.917", "35.162");
                        });
        assertThat(manifest.initialMarkers())
                .extracting(OfflinePackageManifestResponse.InitialMarker::markerId)
                .doesNotContain(APP_MARKER_ID.toString());
        assertThat(manifest.overallSearchArea().areaId()).isEqualTo(OVERALL_AREA_ID.toString());
        assertThat(manifest.expiresAt()).isAfter(beforeRequest);
        assertThat(manifest.packageItems())
                .extracting(OfflinePackageManifestResponse.PackageItem::itemKey)
                .contains(
                        "incident:" + INCIDENT_ID,
                        "missing-person:" + INCIDENT_ID,
                        "op-list:" + INCIDENT_ID,
                        "assigned-area:" + ASSIGNED_AREA_ID,
                        "initial-marker:" + MARKER_ID,
                        "overall-search-area:" + OVERALL_AREA_ID,
                        "tile-manifest:" + manifest.manifestId());

        assertThat(
                        jdbcTemplate.queryForObject(
                                """
                SELECT COUNT(*)
                FROM offline_package_manifest
                WHERE incident_id = ?::uuid
                  AND operational_period_id = ?::uuid
                  AND overall_search_area_id = ?::uuid
                """,
                                Integer.class,
                                INCIDENT_ID.toString(),
                                OP_ID.toString(),
                                OVERALL_AREA_ID.toString()))
                .isOne();
    }

    @Test
    @DisplayName("manifest tile item checksum matches the local tile blob SHA-256")
    void manifestTileItemChecksumMatchesLocalTileBlobSha256() {
        givenSourceRows();

        OfflinePackageManifestResponse manifest =
                service.manifest(INCIDENT_ID.toString(), ACCOUNT_ID);

        assertThat(manifest.tileItems())
                .allSatisfy(
                        tile -> {
                            TileBlobResponse blob =
                                    localTileService.getTile(
                                            tile.styleId(), tile.z(), tile.x(), tile.y());

                            assertThat(blob.bytes()).hasSize(tile.bytes());
                            assertThat(sha256(blob.bytes())).isEqualTo(tile.checksum());
                        });
    }

    @Test
    @DisplayName("manifest source prerequisites missing returns package_manifest_not_ready")
    void manifestSourcePrerequisitesMissingReturnsManifestNotReady() {
        UUID incidentId = UUID.fromString("10000000-0000-4000-8000-000000002999");
        when(incidentMapper.findByIncidentId(incidentId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.manifest(incidentId.toString(), ACCOUNT_ID))
                .isInstanceOfSatisfying(
                        OfflinePackageApiException.class,
                        exception -> {
                            assertThat(exception.errorCode())
                                    .isEqualTo("package_manifest_not_ready");
                            assertThat(exception.status()).isEqualTo(HttpStatus.CONFLICT);
                        });
    }

    private void givenSourceRows() {
        IncidentRecord incident =
                IncidentRecord.builder()
                        .id(INCIDENT_ID)
                        .sourceIncidentId(SOURCE_INCIDENT_ID)
                        .status("OPEN")
                        .version(8L)
                        .build();
        when(incidentMapper.findByIncidentId(INCIDENT_ID)).thenReturn(Optional.of(incident));

        MissingPersonRecord missingPerson =
                MissingPersonRecord.builder()
                        .incidentId(INCIDENT_ID)
                        .displayName("동적 실종자")
                        .photoObjectKey("photo/dynamic.jpg")
                        .appearanceText("검은 모자")
                        .lastSeenLocationText("동쪽 등산로")
                        .lastSeenAt(NOW)
                        .build();
        when(incidentMapper.findMissingPersonByIncidentId(INCIDENT_ID))
                .thenReturn(Optional.of(missingPerson));

        OperationalPeriodRow op =
                new OperationalPeriodRow(
                        OP_ID, INCIDENT_ID, "ACTIVE", 3, NOW, null, "RE_SEARCH", 5L);
        when(operationalPeriodQuery.list(INCIDENT_ID)).thenReturn(List.of(op));
        when(operationalPeriodQuery.current(INCIDENT_ID)).thenReturn(Optional.empty());

        GeoJsonPolygon overallPolygon =
                polygon(
                        "126.910", "35.160", "126.930", "35.160", "126.930", "35.173", "126.910",
                        "35.173");
        when(searchAreaQuery.overallOf(INCIDENT_ID))
                .thenReturn(
                        Optional.of(
                                new OverallSearchAreaResult(
                                        OVERALL_AREA_ID,
                                        INCIDENT_ID,
                                        "ACTIVE",
                                        4L,
                                        overallPolygon,
                                        List.of(),
                                        NOW)));
        SearchAreaRow assignedArea =
                new SearchAreaRow(
                        ASSIGNED_AREA_ID,
                        INCIDENT_ID,
                        OP_ID,
                        OVERALL_AREA_ID,
                        "ACTIVE",
                        "TEAM",
                        6L,
                        polygon(
                                "126.915", "35.161", "126.920", "35.161", "126.920", "35.166",
                                "126.915", "35.166"),
                        List.of(),
                        NOW,
                        1L);
        when(searchAreaQuery.byOp(eq(OP_ID), any()))
                .thenReturn(new SearchAreaCollection(INCIDENT_ID, 6L, List.of(assignedArea)));
        when(assignmentQuery.byOp(OP_ID))
                .thenReturn(
                        List.of(
                                new SearchAreaAssignmentRow(
                                        UUID.fromString("dddddddd-0000-4000-8000-000000002901"),
                                        ASSIGNED_AREA_ID,
                                        ACCOUNT_ID,
                                        ACCOUNT_ID,
                                        NOW,
                                        null,
                                        "ACTIVE",
                                        6L)));

        when(markerService.list(eq(INCIDENT_ID), any(), any(), any()))
                .thenReturn(
                        MarkersServiceResponse.builder()
                                .incidentId(INCIDENT_ID)
                                .markers(
                                        List.of(
                                                MarkerServiceResponse.builder()
                                                        .id(MARKER_ID)
                                                        .incidentId(INCIDENT_ID)
                                                        .opId(OP_ID)
                                                        .dutyShiftId(null)
                                                        .accountId(ACCOUNT_ID)
                                                        .type(MarkerType.CLUE)
                                                        .supportRequestType(null)
                                                        .source(MarkerSource.MOCK_SEED)
                                                        .status(MarkerStatus.ACTIVE)
                                                        .version(7L)
                                                        .location(jtsPoint("126.917", "35.162"))
                                                        .memo("동적 단서")
                                                        .occurredAt(NOW)
                                                        .photoSummary(List.of())
                                                        .build(),
                                                MarkerServiceResponse.builder()
                                                        .id(APP_MARKER_ID)
                                                        .incidentId(INCIDENT_ID)
                                                        .opId(OP_ID)
                                                        .dutyShiftId(null)
                                                        .accountId(ACCOUNT_ID)
                                                        .type(MarkerType.NOTE)
                                                        .supportRequestType(null)
                                                        .source(MarkerSource.APP)
                                                        .status(MarkerStatus.ACTIVE)
                                                        .version(8L)
                                                        .location(jtsPoint("126.918", "35.163"))
                                                        .memo("현장 메모")
                                                        .occurredAt(NOW.plusSeconds(30))
                                                        .photoSummary(List.of())
                                                        .build()))
                                .build());
    }

    private static GeoJsonPolygon polygon(
            String x1,
            String y1,
            String x2,
            String y2,
            String x3,
            String y3,
            String x4,
            String y4) {
        return new GeoJsonPolygon(
                "Polygon",
                List.of(
                        List.of(
                                coord(x1, y1),
                                coord(x2, y2),
                                coord(x3, y3),
                                coord(x4, y4),
                                coord(x1, y1))));
    }

    private static List<BigDecimal> coord(String lon, String lat) {
        return List.of(new BigDecimal(lon), new BigDecimal(lat));
    }

    private static org.locationtech.jts.geom.Point jtsPoint(String lon, String lat) {
        var point =
                GEOMETRY_FACTORY.createPoint(
                        new Coordinate(Double.parseDouble(lon), Double.parseDouble(lat)));
        point.setSRID(4326);
        return point;
    }

    private static String sha256(byte[] bytes) {
        try {
            return "sha256:"
                    + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 digest is unavailable", exception);
        }
    }
}
