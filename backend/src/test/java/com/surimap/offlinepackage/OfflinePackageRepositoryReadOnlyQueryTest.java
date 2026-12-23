package com.surimap.offlinepackage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.surimap.api.service.marker.MarkerService;
import com.surimap.api.service.marker.response.MarkersServiceResponse;
import com.surimap.app.service.offlinepackage.OfflinePackageRepository;
import com.surimap.app.service.offlinepackage.response.OfflinePackageManifestServiceResponse;
import com.surimap.incident.domain.IncidentRecord;
import com.surimap.incident.repository.IncidentMapper;
import com.surimap.maparea.geometry.geojson.GeoJsonPolygon;
import com.surimap.maparea.query.OverallSearchAreaResult;
import com.surimap.maparea.query.SearchAreaAssignmentQuery;
import com.surimap.maparea.query.SearchAreaAssignmentRow;
import com.surimap.maparea.query.SearchAreaCollection;
import com.surimap.maparea.query.SearchAreaFilters;
import com.surimap.maparea.query.SearchAreaQuery;
import com.surimap.maparea.query.SearchAreaRow;
import com.surimap.offlinepackage.dto.TileBlobResponse;
import com.surimap.offlinepackage.dto.TileStyleResponse;
import com.surimap.offlinepackage.repository.OfflinePackageMapper;
import com.surimap.offlinepackage.service.TileService;
import com.surimap.operationalperiod.query.OperationalPeriodQuery;
import com.surimap.operationalperiod.query.OperationalPeriodRow;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;

@DisplayName("OfflinePackageRepository read-only query")
class OfflinePackageRepositoryReadOnlyQueryTest {

    private static final UUID INCIDENT_ID = UUID.fromString("10000000-0000-4000-8000-000000003101");

    @Test
    @DisplayName("source manifest tile items are computed from overall search area coverage")
    void sourceManifestTileItemsUseOverallSearchAreaCoverage() {
        OfflinePackageManifestServiceResponse manifest = sourceManifestForOverallSearchArea();

        assertThat(manifest.getTileItems()).hasSize(48);
        assertThat(manifest.getTileItems())
                .filteredOn(tile -> "osm-local".equals(tile.getStyleId()))
                .hasSize(32)
                .extracting(OfflinePackageManifestServiceResponse.TileItem::getZ)
                .containsOnly(8, 9, 10, 11, 12, 13, 14, 15, 16);
        assertThat(manifest.getTileItems())
                .filteredOn(tile -> "gwangju-building-labels".equals(tile.getStyleId()))
                .hasSize(16)
                .extracting(OfflinePackageManifestServiceResponse.TileItem::getZ)
                .containsOnly(16);
        assertThat(tileKeys(manifest.getTileItems()))
                .contains(
                        "tile:osm-local:8:218:101",
                        "tile:gwangju-building-labels:16:55870:25920",
                        "tile:osm-local:15:27935:12960",
                        "tile:osm-local:15:27936:12961",
                        "tile:osm-local:16:55870:25920",
                        "tile:osm-local:16:55873:25923")
                .doesNotContain("tile:osm-local:16:27925:12681");
        assertThat(manifest.getTileItems())
                .allSatisfy(
                        tile -> {
                            byte[] expected =
                                    tilePayload(
                                            tile.getStyleId(),
                                            tile.getZ(),
                                            tile.getX(),
                                            tile.getY());
                            assertThat(tile.getBytes()).isEqualTo(expected.length);
                            assertThat(tile.getChecksum()).isEqualTo(prefixedSha256(expected));
                        });
    }

    @Test
    @DisplayName("manifest에는 스타일 1개와 Pretendard GOV 글꼴 48개가 지도 자료 항목으로 담긴다")
    void sourceManifest_mapAssetItems_containStyleAndPretendardGlyphRanges() {
        OfflinePackageManifestServiceResponse manifest = sourceManifestForOverallSearchArea();

        assertThat(manifest.getMapAssetItems()).hasSize(49);
        OfflinePackageManifestServiceResponse.MapAssetItem style =
                manifest.getMapAssetItems().get(0);
        assertThat(style.getItemKey()).isEqualTo("style:osm-local");
        assertThat(style.getItemType()).isEqualTo("STYLE");
        assertThat(style.getUrl()).isEqualTo("/tiles/styles/osm-local.json");
        assertThat(style.getChecksum()).isNull();
        assertThat(style.getBytes()).isNull();
        assertThat(manifest.getMapAssetItems())
                .filteredOn(item -> "GLYPH".equals(item.getItemType()))
                .hasSize(48)
                .extracting(OfflinePackageManifestServiceResponse.MapAssetItem::getItemKey)
                .contains(
                        "glyph:Pretendard GOV:0-255",
                        "glyph:Pretendard GOV:8192-8447",
                        "glyph:Pretendard GOV:12288-12543",
                        "glyph:Pretendard GOV:12544-12799",
                        "glyph:Pretendard GOV:44032-44287",
                        "glyph:Pretendard GOV:55040-55295")
                .doesNotContain("glyph:Pretendard GOV:19968-20223");
        OfflinePackageManifestServiceResponse.MapAssetItem hangulGlyph =
                manifest.getMapAssetItems().stream()
                        .filter(
                                item ->
                                        item.getItemKey()
                                                .equals("glyph:Pretendard GOV:44032-44287"))
                        .findFirst()
                        .orElseThrow();
        byte[] expected = glyphPayload("Pretendard GOV", "44032-44287");
        assertThat(hangulGlyph.getUrl()).isEqualTo("/tiles/fonts/Pretendard%20GOV/44032-44287.pbf");
        assertThat(hangulGlyph.getBytes()).isEqualTo(expected.length);
        assertThat(hangulGlyph.getChecksum()).isEqualTo(prefixedSha256(expected));
    }

    @Test
    @DisplayName("한 시간 안에 manifest를 다시 요청하면 타일과 글꼴을 타일 서버에서 다시 받지 않는다")
    void manifest_requestedAgainWithinOneHour_reusesTileAndGlyphChecksums() {
        // given: manifest를 한 번 요청했다.
        Clock clock = Mockito.mock(Clock.class);
        when(clock.instant()).thenReturn(Instant.EPOCH);
        GzipFixtureTileService tileService = new GzipFixtureTileService();
        OfflinePackageRepository repository = repositoryForOverallSearchArea(tileService, clock);
        OfflinePackageManifestServiceResponse first =
                repository.manifest(INCIDENT_ID.toString(), null);
        assertThat(tileService.requests).isEqualTo(96);

        // when: 59분 뒤에 다시 요청한다.
        when(clock.instant()).thenReturn(Instant.EPOCH.plus(Duration.ofMinutes(59)));
        OfflinePackageManifestServiceResponse second =
                repository.manifest(INCIDENT_ID.toString(), null);

        // then: 타일 서버에 요청하지 않고 같은 항목이 담긴다.
        assertThat(tileService.requests).isEqualTo(96);
        assertThat(second.getTileItems())
                .usingRecursiveComparison()
                .isEqualTo(first.getTileItems());
        assertThat(second.getMapAssetItems())
                .usingRecursiveComparison()
                .isEqualTo(first.getMapAssetItems());
    }

    @Test
    @DisplayName("한 시간이 지나면 타일 서버에서 다시 받은 타일의 체크섬이 manifest에 담긴다")
    void manifest_requestedAfterOneHour_containsChecksumOfReplacedTiles() {
        // given: manifest를 한 번 요청한 뒤 타일 서버의 타일이 바뀌었다.
        Clock clock = Mockito.mock(Clock.class);
        when(clock.instant()).thenReturn(Instant.EPOCH);
        GzipFixtureTileService tileService = new GzipFixtureTileService();
        OfflinePackageRepository repository = repositoryForOverallSearchArea(tileService, clock);
        repository.manifest(INCIDENT_ID.toString(), null);
        tileService.suffix = ":replaced";

        // when: 한 시간 뒤에 다시 요청한다.
        when(clock.instant()).thenReturn(Instant.EPOCH.plus(Duration.ofHours(1)));
        OfflinePackageManifestServiceResponse manifest =
                repository.manifest(INCIDENT_ID.toString(), null);

        // then: 바뀐 타일의 체크섬이 담긴다.
        assertThat(manifest.getTileItems())
                .filteredOn(tile -> "tile:osm-local:8:218:101".equals(tile.getItemKey()))
                .extracting(OfflinePackageManifestServiceResponse.TileItem::getChecksum)
                .containsExactly(
                        prefixedSha256(
                                "downloaded:osm-local:8:218:101:replaced"
                                        .getBytes(StandardCharsets.UTF_8)));
    }

    private static OfflinePackageManifestServiceResponse sourceManifestForOverallSearchArea() {
        return repositoryForOverallSearchArea(new GzipFixtureTileService(), Clock.systemUTC())
                .manifest(INCIDENT_ID.toString(), null);
    }

    private static OfflinePackageRepository repositoryForOverallSearchArea(
            TileService tileService, Clock clock) {
        UUID incidentId = INCIDENT_ID;
        UUID opId = UUID.fromString("88888888-0000-4000-8000-000000003101");
        UUID overallAreaId = UUID.fromString("bbbbbbbb-0000-4000-8000-000000003101");
        OfflinePackageMapper mapper = Mockito.mock(OfflinePackageMapper.class);
        IncidentMapper incidentMapper = Mockito.mock(IncidentMapper.class);
        OperationalPeriodQuery operationalPeriodQuery = Mockito.mock(OperationalPeriodQuery.class);
        SearchAreaQuery searchAreaQuery = Mockito.mock(SearchAreaQuery.class);
        SearchAreaAssignmentQuery assignmentQuery = Mockito.mock(SearchAreaAssignmentQuery.class);
        MarkerService markerService = Mockito.mock(MarkerService.class);
        OfflinePackageRepository repository =
                new OfflinePackageRepository(
                        mapper,
                        provider(incidentMapper),
                        provider(operationalPeriodQuery),
                        provider(searchAreaQuery),
                        provider(assignmentQuery),
                        provider(markerService),
                        provider(tileService),
                        clock);
        IncidentRecord incident =
                IncidentRecord.open(
                        incidentId,
                        UUID.fromString("00000000-0000-4000-8000-000000003101"),
                        null,
                        null);
        GeoJsonPolygon overallSearchArea =
                polygon(
                        "126.904000",
                        "35.158000",
                        "126.923000",
                        "35.158000",
                        "126.923000",
                        "35.173000",
                        "126.904000",
                        "35.173000");

        when(mapper.findCurrentManifestByIncident(incidentId.toString())).thenReturn(null);
        when(incidentMapper.findByIncidentId(incidentId)).thenReturn(Optional.of(incident));
        when(incidentMapper.findMissingPersonByIncidentId(incidentId)).thenReturn(Optional.empty());
        when(operationalPeriodQuery.list(incidentId))
                .thenReturn(
                        List.of(
                                new OperationalPeriodRow(
                                        opId,
                                        incidentId,
                                        "ACTIVE",
                                        1,
                                        Instant.EPOCH,
                                        null,
                                        null,
                                        1L)));
        when(searchAreaQuery.overallOf(incidentId))
                .thenReturn(
                        Optional.of(
                                new OverallSearchAreaResult(
                                        overallAreaId,
                                        incidentId,
                                        "ACTIVE",
                                        1L,
                                        overallSearchArea,
                                        List.of(),
                                        Instant.EPOCH)));
        when(searchAreaQuery.byOp(eq(opId), any(SearchAreaFilters.class)))
                .thenReturn(new SearchAreaCollection(incidentId, 0L, List.of()));
        when(assignmentQuery.byOp(opId)).thenReturn(List.of());
        when(markerService.list(eq(incidentId), any(), any(), any()))
                .thenReturn(
                        MarkersServiceResponse.builder()
                                .incidentId(incidentId)
                                .markers(List.of())
                                .build());

        return repository;
    }

    @Test
    @DisplayName("source manifest에는 요청한 계정에 배정된 구역만 담긴다")
    void sourceManifest_requestingAccount_exposesOnlyAssignedAreas() {
        UUID incidentId = UUID.fromString("10000000-0000-4000-8000-000000003201");
        UUID opId = UUID.fromString("88888888-0000-4000-8000-000000003201");
        UUID overallAreaId = UUID.fromString("bbbbbbbb-0000-4000-8000-000000003201");
        UUID requestingAccountId = UUID.fromString("11111111-0000-4000-8000-000000003201");
        UUID otherAccountId = UUID.fromString("11111111-0000-4000-8000-000000003202");
        UUID assignedAreaId = UUID.fromString("cccccccc-0000-4000-8000-000000003201");
        UUID otherAreaId = UUID.fromString("cccccccc-0000-4000-8000-000000003202");
        OfflinePackageMapper mapper = Mockito.mock(OfflinePackageMapper.class);
        IncidentMapper incidentMapper = Mockito.mock(IncidentMapper.class);
        OperationalPeriodQuery operationalPeriodQuery = Mockito.mock(OperationalPeriodQuery.class);
        SearchAreaQuery searchAreaQuery = Mockito.mock(SearchAreaQuery.class);
        SearchAreaAssignmentQuery assignmentQuery = Mockito.mock(SearchAreaAssignmentQuery.class);
        MarkerService markerService = Mockito.mock(MarkerService.class);
        OfflinePackageRepository repository =
                new OfflinePackageRepository(
                        mapper,
                        provider(incidentMapper),
                        provider(operationalPeriodQuery),
                        provider(searchAreaQuery),
                        provider(assignmentQuery),
                        provider(markerService),
                        provider(new GzipFixtureTileService()),
                        Clock.systemUTC());
        IncidentRecord incident =
                IncidentRecord.open(
                        incidentId,
                        UUID.fromString("00000000-0000-4000-8000-000000003201"),
                        null,
                        null);
        GeoJsonPolygon geometry =
                polygon(
                        "126.904000",
                        "35.158000",
                        "126.923000",
                        "35.158000",
                        "126.923000",
                        "35.173000",
                        "126.904000",
                        "35.173000");

        when(mapper.findCurrentManifestByIncident(incidentId.toString())).thenReturn(null);
        when(incidentMapper.findByIncidentId(incidentId)).thenReturn(Optional.of(incident));
        when(incidentMapper.findMissingPersonByIncidentId(incidentId)).thenReturn(Optional.empty());
        when(operationalPeriodQuery.list(incidentId))
                .thenReturn(
                        List.of(
                                new OperationalPeriodRow(
                                        opId,
                                        incidentId,
                                        "ACTIVE",
                                        1,
                                        Instant.EPOCH,
                                        null,
                                        null,
                                        1L)));
        when(searchAreaQuery.overallOf(incidentId))
                .thenReturn(
                        Optional.of(
                                new OverallSearchAreaResult(
                                        overallAreaId,
                                        incidentId,
                                        "ACTIVE",
                                        1L,
                                        geometry,
                                        List.of(),
                                        Instant.EPOCH)));
        when(searchAreaQuery.byOp(eq(opId), any(SearchAreaFilters.class)))
                .thenReturn(
                        new SearchAreaCollection(
                                incidentId,
                                1L,
                                List.of(
                                        areaRow(
                                                assignedAreaId,
                                                incidentId,
                                                opId,
                                                overallAreaId,
                                                geometry),
                                        areaRow(
                                                otherAreaId,
                                                incidentId,
                                                opId,
                                                overallAreaId,
                                                geometry))));
        when(assignmentQuery.byOp(opId))
                .thenReturn(
                        List.of(
                                new SearchAreaAssignmentRow(
                                        UUID.randomUUID(),
                                        assignedAreaId,
                                        requestingAccountId,
                                        requestingAccountId,
                                        Instant.EPOCH,
                                        null,
                                        "ACTIVE",
                                        1L),
                                new SearchAreaAssignmentRow(
                                        UUID.randomUUID(),
                                        otherAreaId,
                                        otherAccountId,
                                        otherAccountId,
                                        Instant.EPOCH,
                                        null,
                                        "ACTIVE",
                                        1L)));
        when(markerService.list(eq(incidentId), any(), any(), any()))
                .thenReturn(
                        MarkersServiceResponse.builder()
                                .incidentId(incidentId)
                                .markers(List.of())
                                .build());

        OfflinePackageManifestServiceResponse manifest =
                repository.manifest(incidentId.toString(), requestingAccountId);

        assertThat(manifest.getAssignedAreas())
                .extracting(OfflinePackageManifestServiceResponse.AssignedArea::getAreaId)
                .containsExactly(assignedAreaId.toString());
    }

    private static byte[] tilePayload(String style, int z, int x, int y) {
        return "downloaded:%s:%d:%d:%d".formatted(style, z, x, y).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] glyphPayload(String fontStack, String range) {
        return "glyph:%s:%s".formatted(fontStack, range).getBytes(StandardCharsets.UTF_8);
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
                                point(x1, y1),
                                point(x2, y2),
                                point(x3, y3),
                                point(x4, y4),
                                point(x1, y1))));
    }

    private static List<BigDecimal> point(String lon, String lat) {
        return List.of(new BigDecimal(lon), new BigDecimal(lat));
    }

    private static SearchAreaRow areaRow(
            UUID areaId, UUID incidentId, UUID opId, UUID parentAreaId, GeoJsonPolygon geometry) {
        return new SearchAreaRow(
                areaId,
                incidentId,
                opId,
                parentAreaId,
                "ACTIVE",
                "TEAM",
                1L,
                geometry,
                List.of(),
                Instant.EPOCH,
                1L);
    }

    private static List<String> tileKeys(
            List<OfflinePackageManifestServiceResponse.TileItem> tiles) {
        return tiles.stream()
                .map(OfflinePackageManifestServiceResponse.TileItem::getItemKey)
                .toList();
    }

    private static <T> StaticObjectProvider<T> provider(T value) {
        return new StaticObjectProvider<>(value);
    }

    private static String prefixedSha256(byte[] bytes) {
        try {
            return "sha256:"
                    + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 digest is unavailable", exception);
        }
    }

    private static byte[] gzip(byte[] bytes) {
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
                gzip.write(bytes);
            }
            return output.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("gzip test fixture cannot be encoded", exception);
        }
    }

    private static final class GzipFixtureTileService implements TileService {

        private int requests;
        private String suffix = "";

        @Override
        public TileStyleResponse getStyle(String styleId) {
            throw new UnsupportedOperationException("style is not used by this test");
        }

        @Override
        public TileBlobResponse getTile(String style, int z, int x, int y) {
            requests += 1;
            String payload = new String(tilePayload(style, z, x, y), StandardCharsets.UTF_8);
            return new TileBlobResponse(
                    MediaType.valueOf("application/x-protobuf"),
                    gzip((payload + suffix).getBytes(StandardCharsets.UTF_8)),
                    "gzip");
        }

        @Override
        public TileBlobResponse getGlyph(String fontStack, String range) {
            requests += 1;
            return new TileBlobResponse(
                    MediaType.valueOf("application/x-protobuf"),
                    gzip(glyphPayload(fontStack, range)),
                    "gzip");
        }
    }

    private record StaticObjectProvider<T>(T value) implements ObjectProvider<T> {

        @Override
        public T getObject(Object... args) throws BeansException {
            return value;
        }

        @Override
        public T getObject() throws BeansException {
            return value;
        }

        @Override
        public T getIfAvailable() throws BeansException {
            return value;
        }

        @Override
        public T getIfAvailable(Supplier<T> defaultSupplier) throws BeansException {
            return value == null ? defaultSupplier.get() : value;
        }

        @Override
        public T getIfUnique() throws BeansException {
            return value;
        }

        @Override
        public Stream<T> stream() {
            return value == null ? Stream.empty() : Stream.of(value);
        }

        @Override
        public Iterator<T> iterator() {
            return stream().iterator();
        }
    }
}
