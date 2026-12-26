package com.surimap.app.service.offlinepackage;

import com.surimap.api.service.marker.MarkerService;
import com.surimap.api.service.marker.response.MarkersServiceResponse;
import com.surimap.api.service.marker.response.MarkersServiceResponse.MarkerServiceResponse;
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
import com.surimap.domain.marker.MarkerSource;
import com.surimap.incident.domain.IncidentRecord;
import com.surimap.incident.domain.MissingPersonRecord;
import com.surimap.incident.repository.IncidentMapper;
import com.surimap.maparea.geometry.geojson.GeoJsonPolygon;
import com.surimap.maparea.query.OverallSearchAreaResult;
import com.surimap.maparea.query.SearchAreaAssignmentQuery;
import com.surimap.maparea.query.SearchAreaCollection;
import com.surimap.maparea.query.SearchAreaFilters;
import com.surimap.maparea.query.SearchAreaQuery;
import com.surimap.maparea.query.SearchAreaRow;
import com.surimap.offlinepackage.dto.TileBlobResponse;
import com.surimap.offlinepackage.exception.OfflinePackageApiException;
import com.surimap.offlinepackage.exception.TileUnavailableException;
import com.surimap.offlinepackage.repository.OfflinePackageManifestRecord;
import com.surimap.offlinepackage.repository.OfflinePackageMapper;
import com.surimap.offlinepackage.service.LocalTileService;
import com.surimap.offlinepackage.service.TileService;
import com.surimap.operationalperiod.query.OperationalPeriodQuery;
import com.surimap.operationalperiod.query.OperationalPeriodRow;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import org.locationtech.jts.geom.Point;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;

@Repository
public class OfflinePackageRepository {

    public static final String INCIDENT_ALIAS = "inc-precinct-first-001";
    public static final String INCIDENT_ID = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaa0001";
    public static final String MANIFEST_ALIAS = "tile-manifest-inc-precinct-001";
    public static final String MANIFEST_ID = "77777777-0000-4000-8000-000000000701";
    private static final long GENERATED_MANIFEST_TTL_HOURS = 6L;
    // 타일 서버의 파일을 바꾸면 늦어도 이 시간이 지난 뒤의 요청부터 새 체크섬이 manifest에 담긴다.
    private static final Duration MAP_FILE_DIGEST_TTL = Duration.ofHours(1);
    // 값은 infra/docker/tileserver/styles/osm-local/style.json의 소스 정의와 같다.
    private static final List<TileSourceRange> TILE_SOURCES =
            List.of(
                    new TileSourceRange("osm-local", 8, 16),
                    new TileSourceRange("gwangju-building-labels", 16, 16));
    private static final String MAP_STYLE_ID = "osm-local";
    private static final String GLYPH_FONT_STACK = "Pretendard GOV";
    // 영문과 기본 문장 부호, 일반 문장 부호, CJK 기호, 한글 호환 자모, 한글 음절(U+AC00~U+D7A3) 블록이다.
    private static final List<String> GLYPH_RANGES =
            Stream.concat(Stream.of(0, 32, 48, 49), IntStream.rangeClosed(172, 215).boxed())
                    .map(block -> "%d-%d".formatted(block * 256, block * 256 + 255))
                    .toList();
    private static final String INCIDENT_DB_ID = INCIDENT_ID;
    private static final String OP_ALIAS = "op-precinct-001-op1";
    private static final String OP_DB_ID = "88888888-8888-8888-8888-888888880001";
    private static final String OVERALL_SEARCH_AREA_ALIAS = "osa-precinct-001";
    private static final String OVERALL_SEARCH_AREA_DB_ID = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbb0001";
    private static final String ASSIGNED_AREA_ALIAS = "area-precinct-a1";
    private static final String ASSIGNED_AREA_DB_ID = "cccccccc-cccc-cccc-cccc-cccccccc0001";
    private static final String MANIFEST_DB_ID = MANIFEST_ID;
    private static final String PURGED_MANIFEST_HASH =
            "0000000000000000000000000000000000000000000000000000000000000000";
    private static final Map<String, String> KNOWN_DB_IDS_BY_ALIAS =
            Map.ofEntries(
                    Map.entry(INCIDENT_ALIAS, INCIDENT_DB_ID),
                    Map.entry(OP_ALIAS, OP_DB_ID),
                    Map.entry(OVERALL_SEARCH_AREA_ALIAS, OVERALL_SEARCH_AREA_DB_ID),
                    Map.entry("osa-precinct-001-v1", OVERALL_SEARCH_AREA_DB_ID),
                    Map.entry(ASSIGNED_AREA_ALIAS, ASSIGNED_AREA_DB_ID),
                    Map.entry(MANIFEST_ALIAS, MANIFEST_DB_ID));

    private final OfflinePackageMapper mapper;
    private final IncidentMapper incidentMapper;
    private final OperationalPeriodQuery operationalPeriodQuery;
    private final SearchAreaQuery searchAreaQuery;
    private final SearchAreaAssignmentQuery assignmentQuery;
    private final MarkerService markerService;
    private final TileService tileService;
    private final Clock clock;
    // manifest()의 lock을 잡은 채로만 읽고 쓴다.
    private final Map<String, MapFileDigest> mapFileDigests = new HashMap<>();

    @Autowired
    public OfflinePackageRepository(
            OfflinePackageMapper mapper,
            ObjectProvider<IncidentMapper> incidentMapper,
            ObjectProvider<OperationalPeriodQuery> operationalPeriodQuery,
            ObjectProvider<SearchAreaQuery> searchAreaQuery,
            ObjectProvider<SearchAreaAssignmentQuery> assignmentQuery,
            ObjectProvider<MarkerService> markerService,
            ObjectProvider<TileService> tileService,
            Clock clock) {
        this(
                mapper,
                incidentMapper == null ? null : incidentMapper.getIfAvailable(),
                operationalPeriodQuery == null ? null : operationalPeriodQuery.getIfAvailable(),
                searchAreaQuery == null ? null : searchAreaQuery.getIfAvailable(),
                assignmentQuery == null ? null : assignmentQuery.getIfAvailable(),
                markerService == null ? null : markerService.getIfAvailable(),
                tileService == null ? null : tileService.getIfAvailable(LocalTileService::new),
                clock);
    }

    private OfflinePackageRepository(
            OfflinePackageMapper mapper,
            IncidentMapper incidentMapper,
            OperationalPeriodQuery operationalPeriodQuery,
            SearchAreaQuery searchAreaQuery,
            SearchAreaAssignmentQuery assignmentQuery,
            MarkerService markerService,
            TileService tileService,
            Clock clock) {
        this.mapper = mapper;
        this.incidentMapper = incidentMapper;
        this.operationalPeriodQuery = operationalPeriodQuery;
        this.searchAreaQuery = searchAreaQuery;
        this.assignmentQuery = assignmentQuery;
        this.markerService = markerService;
        this.tileService = tileService == null ? new LocalTileService() : tileService;
        this.clock = clock;
    }

    // 배정 구역에는 요청한 계정에 배정된 구역만 담긴다.
    // 첫 버전의 행은 타일을 조회하기 전에 커밋되어야 하므로 이 메서드를 트랜잭션으로 묶지 않는다.
    // 커밋하지 않은 채 타일을 조회하면, 그동안 지휘관이 사건 전체 구역을 고쳐도 올릴 버전이 없다.
    // shortcut: 고친 도형이 커밋되기 직전에 첫 버전의 행이 커밋되고 도형까지 다시 읽히면 버전이 오르지 않는다. 실제로 생기면 두 요청에서 사건 행을 잠근다.
    public synchronized OfflinePackageManifestServiceResponse manifest(
            String incidentId, UUID accountId) {
        String incidentDbId = incidentDbId(incidentId);
        OfflinePackageManifestRecord current = mapper.findCurrentManifestByIncident(incidentDbId);
        if (current == null) {
            current = insertFirstManifest(incidentDbId, accountId);
        }
        if (PURGED_MANIFEST_HASH.equals(current.manifestHash())) {
            throw new OfflinePackageApiException("package_purged", HttpStatus.GONE);
        }
        // 첫 버전의 행을 넣기 전에 읽은 도형은 그사이 바뀌었을 수 있으므로 다시 읽는다.
        SourceSnapshot sourceSnapshot =
                sourceSnapshot(UUID.fromString(incidentDbId), accountId)
                        .orElseThrow(OfflinePackageRepository::manifestNotReady);
        return manifestFromSource(current, sourceSnapshot);
    }

    private OfflinePackageManifestRecord insertFirstManifest(String incidentDbId, UUID accountId) {
        UUID incidentUuid = UUID.fromString(incidentDbId);
        SourceSnapshot snapshot =
                sourceSnapshot(incidentUuid, accountId)
                        .orElseThrow(OfflinePackageRepository::manifestNotReady);
        int manifestVersion = 1;
        String manifestId = manifestDbId("generated:" + incidentDbId + ":" + manifestVersion);
        String manifestHash = sourceHash(snapshot.manifestHashSource());
        OffsetDateTime serverTs = serverNow();
        OffsetDateTime expiresAt = generatedManifestExpiresAt(serverTs);
        mapper.insertManifest(
                manifestId,
                incidentDbId,
                manifestVersion,
                snapshot.currentOp().opId().toString(),
                snapshot.overallSearchArea().id().toString(),
                snapshot.overallSearchArea().version(),
                manifestHash,
                expiresAt,
                serverTs);
        return new OfflinePackageManifestRecord(
                UUID.fromString(manifestId),
                incidentUuid,
                manifestVersion,
                snapshot.overallSearchArea().id(),
                snapshot.overallSearchArea().version(),
                manifestHash,
                expiresAt);
    }

    private Optional<SourceSnapshot> sourceSnapshot(UUID incidentId, UUID accountId) {
        if (incidentMapper == null
                || operationalPeriodQuery == null
                || searchAreaQuery == null
                || assignmentQuery == null
                || markerService == null) {
            return Optional.empty();
        }
        Optional<IncidentRecord> incident = incidentMapper.findByIncidentId(incidentId);
        if (incident.isEmpty()) {
            return Optional.empty();
        }
        List<OperationalPeriodRow> queriedOperationalPeriods =
                operationalPeriodQuery.list(incidentId);
        List<OperationalPeriodRow> operationalPeriods =
                queriedOperationalPeriods == null ? List.of() : queriedOperationalPeriods;
        if (operationalPeriods.isEmpty()) {
            return Optional.empty();
        }
        Optional<OverallSearchAreaResult> overallSearchArea = searchAreaQuery.overallOf(incidentId);
        if (overallSearchArea.isEmpty()) {
            return Optional.empty();
        }

        OperationalPeriodRow currentOp =
                operationalPeriods.stream()
                        .filter(op -> "ACTIVE".equals(op.status()))
                        .findFirst()
                        .orElse(operationalPeriods.get(0));
        SearchAreaCollection opAreas =
                searchAreaQuery.byOp(currentOp.opId(), SearchAreaFilters.empty());
        Map<UUID, SearchAreaRow> areasById =
                opAreas == null
                        ? Map.of()
                        : opAreas.areas().stream()
                                .collect(
                                        Collectors.toMap(
                                                SearchAreaRow::id,
                                                row -> row,
                                                (left, right) -> left,
                                                LinkedHashMap::new));
        var queriedAssignments = assignmentQuery.byOp(currentOp.opId());
        Set<UUID> assignedAreaIds =
                queriedAssignments == null
                        ? Set.of()
                        : queriedAssignments.stream()
                                .filter(row -> row.assignedAccountId().equals(accountId))
                                .map(row -> row.searchAreaId())
                                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<SearchAreaRow> assignedAreas =
                assignedAreaIds.stream().map(areasById::get).filter(Objects::nonNull).toList();
        MarkersServiceResponse markerResult = markerService.list(incidentId, null, null, null);
        List<MarkerServiceResponse> markers =
                markerResult == null ? List.of() : markerResult.getMarkers();

        return Optional.of(
                new SourceSnapshot(
                        incident.get(),
                        incidentMapper.findMissingPersonByIncidentId(incidentId).orElse(null),
                        operationalPeriods.stream()
                                .sorted(
                                        Comparator.comparingInt(
                                                OperationalPeriodRow::sequenceNumber))
                                .toList(),
                        currentOp,
                        overallSearchArea.get(),
                        assignedAreas,
                        markers.stream()
                                .filter(OfflinePackageRepository::isInitialReferenceMarker)
                                .filter(marker -> marker.getLocation() != null)
                                .sorted(
                                        Comparator.comparing(
                                                        MarkerServiceResponse::getOccurredAt,
                                                        Comparator.nullsLast(
                                                                Comparator.naturalOrder()))
                                                .thenComparing(MarkerServiceResponse::getId))
                                .toList()));
    }

    private static boolean isInitialReferenceMarker(MarkerServiceResponse marker) {
        return marker.getSource() == MarkerSource.MOCK_SEED
                || marker.getSource() == MarkerSource.SYSTEM;
    }

    private static OfflinePackageApiException manifestNotReady() {
        return new OfflinePackageApiException("package_manifest_not_ready", HttpStatus.CONFLICT);
    }

    private OfflinePackageManifestServiceResponse manifestFromSource(
            OfflinePackageManifestRecord record, SourceSnapshot source) {
        String incidentId = source.incident().getId().toString();
        String manifestId = manifestPublicId(record);
        return OfflinePackageManifestServiceResponse.builder()
                .manifestId(manifestId)
                .incidentId(incidentId)
                .manifestVersion(record.manifestVersion())
                .expiresAt(record.expiresAt())
                .packageHash("sha256:" + record.manifestHash())
                .incident(
                        IncidentMetadata.builder()
                                .incidentId(incidentId)
                                .status(source.incident().getStatus())
                                .packageContext(
                                        "OPEN".equals(source.incident().getStatus())
                                                ? "CURRENT"
                                                : "TERMINAL")
                                .sourceFixture(source.incident().getSourceIncidentId().toString())
                                .build())
                .missingPerson(missingPersonFromSource(source.missingPerson()))
                .operationalPeriods(
                        source.operationalPeriods().stream()
                                .map(
                                        op ->
                                                OperationalPeriod.builder()
                                                        .opId(op.opId().toString())
                                                        .incidentId(op.incidentId().toString())
                                                        .sequenceNumber(op.sequenceNumber())
                                                        .status(op.status())
                                                        .version(op.version())
                                                        .build())
                                .toList())
                .assignedAreas(
                        source.assignedAreas().stream()
                                .map(
                                        area ->
                                                AssignedArea.builder()
                                                        .areaId(area.id().toString())
                                                        .incidentId(area.incidentId().toString())
                                                        .opId(area.opId().toString())
                                                        .status(area.status())
                                                        .version(area.version())
                                                        .build())
                                .toList())
                .initialMarkers(
                        source.initialMarkers().stream()
                                .map(
                                        marker ->
                                                InitialMarker.builder()
                                                        .markerId(marker.getId().toString())
                                                        .incidentId(
                                                                marker.getIncidentId().toString())
                                                        .opId(marker.getOpId().toString())
                                                        .coordinate(
                                                                coordinate(marker.getLocation()))
                                                        .status(marker.getStatus().name())
                                                        .build())
                                .toList())
                .overallSearchArea(
                        OverallSearchArea.builder()
                                .areaId(source.overallSearchArea().id().toString())
                                .incidentId(source.overallSearchArea().incidentId().toString())
                                .areaLevel("OVERALL")
                                .status(source.overallSearchArea().status())
                                .overallAreaHash(
                                        sourceHash(
                                                "overall:"
                                                        + source.overallSearchArea().id()
                                                        + ":"
                                                        + source.overallSearchArea().version()))
                                .polygon(source.overallSearchArea().geometry().outerRing())
                                .build())
                .tileItems(tileItems(source.overallSearchArea().geometry()))
                .packageItems(sourcePackageItems(manifestId, source))
                .mapAssetItems(mapAssetItems())
                .build();
    }

    private static MissingPerson missingPersonFromSource(MissingPersonRecord missingPerson) {
        if (missingPerson == null) {
            return null;
        }
        return MissingPerson.builder()
                .incidentId(missingPerson.getIncidentId().toString())
                .displayName(missingPerson.getDisplayName())
                .photoObjectKey(missingPerson.getPhotoObjectKey())
                .appearanceText(missingPerson.getAppearanceText())
                .lastSeenLocationText(missingPerson.getLastSeenLocationText())
                .lastSeenAt(
                        missingPerson.getLastSeenAt() == null
                                ? null
                                : OffsetDateTime.ofInstant(
                                        missingPerson.getLastSeenAt(), ZoneOffset.UTC))
                .build();
    }

    // 수색 구역 lock을 잡은 채 호출되므로, manifest()와 교착되지 않도록 이 객체의 lock은 잡지 않는다.
    public void createNextManifestForOverallAreaChange(
            String incidentId,
            String overallSearchAreaId,
            long overallSearchAreaVersion,
            String sourceHash) {
        String incidentDbId = incidentDbId(incidentId);
        String overallSearchAreaDbId = searchAreaDbId(overallSearchAreaId);
        OfflinePackageManifestRecord current = mapper.findCurrentManifestByIncident(incidentDbId);
        if (current == null) {
            return;
        }
        if (PURGED_MANIFEST_HASH.equals(current.manifestHash())) {
            return;
        }
        if (incidentMapper != null
                && incidentMapper
                        .findByIncidentId(UUID.fromString(incidentDbId))
                        .filter(incident -> !"OPEN".equals(incident.getStatus()))
                        .isPresent()) {
            return;
        }
        if (current.overallSearchAreaId().toString().equals(overallSearchAreaDbId)
                && current.overallSearchAreaVersion() >= overallSearchAreaVersion) {
            return;
        }

        int nextManifestVersion = current.manifestVersion() + 1;
        String nextManifestId = nextManifestId(incidentDbId, nextManifestVersion);
        OffsetDateTime serverTs = serverNow();
        OffsetDateTime expiresAt = generatedManifestExpiresAt(serverTs);
        mapper.insertNextManifestFrom(
                current.id().toString(),
                manifestDbId(nextManifestId),
                nextManifestVersion,
                overallSearchAreaDbId,
                overallSearchAreaVersion,
                manifestHash(incidentId, overallSearchAreaId, overallSearchAreaVersion, sourceHash),
                expiresAt,
                serverTs);
    }

    // 반환값은 이번 호출에서 payload를 정리한 manifest 행 수다. 이미 정리한 행은 세지 않는다.
    public synchronized long purgeIncidentPackage(UUID incidentId) {
        return mapper.sanitizeManifestPayloadsByIncident(
                incidentId.toString(), PURGED_MANIFEST_HASH, serverNow());
    }

    private static List<PackageItem> sourcePackageItems(String manifestId, SourceSnapshot source) {
        List<PackageItem> items = new ArrayList<>();
        String incidentId = source.incident().getId().toString();
        items.add(
                item(
                        "incident:" + incidentId,
                        "INCIDENT_META",
                        source.incident().getVersion(),
                        prefixedSourceHash(
                                "incident:" + incidentId + ":" + source.incident().getVersion())));
        items.add(
                item(
                        "missing-person:" + incidentId,
                        "MISSING_PERSON_CACHE",
                        source.missingPerson() == null ? 0L : source.incident().getVersion(),
                        prefixedSourceHash(
                                "missing-person:"
                                        + incidentId
                                        + ":"
                                        + source.missingPersonHash())));
        items.add(
                item(
                        "op-list:" + incidentId,
                        "OP_LIST",
                        source.maxOperationalPeriodVersion(),
                        prefixedSourceHash("op-list:" + source.operationalPeriodHash())));
        String assignedAreaKey =
                source.assignedAreas().isEmpty()
                        ? "assigned-area:none:" + incidentId
                        : "assigned-area:" + source.assignedAreas().get(0).id();
        items.add(
                item(
                        assignedAreaKey,
                        "ASSIGNED_AREA",
                        source.maxAssignedAreaVersion(),
                        prefixedSourceHash("assigned-area:" + source.assignedAreaHash())));
        String markerKey =
                source.initialMarkers().isEmpty()
                        ? "initial-marker:none:" + incidentId
                        : "initial-marker:" + source.initialMarkers().get(0).getId();
        items.add(
                item(
                        markerKey,
                        "INITIAL_MARKER",
                        source.maxMarkerVersion(),
                        prefixedSourceHash("initial-marker:" + source.markerHash())));
        items.add(
                item(
                        "overall-search-area:" + source.overallSearchArea().id(),
                        "OVERALL_SEARCH_AREA",
                        source.overallSearchArea().version(),
                        prefixedSourceHash(
                                "overall:"
                                        + source.overallSearchArea().id()
                                        + ":"
                                        + source.overallSearchArea().version())));
        items.add(
                item(
                        "tile-manifest:" + manifestId,
                        "TILE",
                        1L,
                        prefixedSourceHash("tile-manifest:" + manifestId)));
        return List.copyOf(items);
    }

    private static PackageItem item(
            String itemKey, String itemType, long sourceVersion, String sourceHash) {
        return PackageItem.builder()
                .itemKey(itemKey)
                .itemType(itemType)
                .sourceVersion(sourceVersion)
                .sourceHash(sourceHash)
                .build();
    }

    private List<TileItem> fixtureTileItems() {
        return LocalTileService.manifestTiles().stream()
                .map(tile -> tile(tile.styleId(), tile.z(), tile.x(), tile.y()))
                .toList();
    }

    private List<TileItem> tileItems(GeoJsonPolygon overallSearchArea) {
        if (tileService instanceof LocalTileService) {
            return fixtureTileItems();
        }
        return TILE_SOURCES.stream()
                .flatMap(
                        source ->
                                OverallSearchAreaTileCoverage.covering(
                                        overallSearchArea,
                                        source.styleId(),
                                        source.minZ(),
                                        source.maxZ())
                                        .stream())
                .map(tile -> tile(tile.styleId(), tile.z(), tile.x(), tile.y()))
                .toList();
    }

    private TileItem tile(String styleId, int z, int x, int y) {
        String itemKey = "tile:%s:%d:%d:%d".formatted(styleId, z, x, y);
        MapFileDigest digest = mapFileDigest(itemKey, () -> tileService.getTile(styleId, z, x, y));
        return TileItem.builder()
                .itemKey(itemKey)
                .styleId(styleId)
                .z(z)
                .x(x)
                .y(y)
                .url("local://tiles/%s/%d/%d/%d.pbf".formatted(INCIDENT_ALIAS, z, x, y))
                .checksum(digest.checksum())
                .bytes(digest.bytes())
                .build();
    }

    // manifest를 요청할 때마다 모든 파일을 타일 서버에서 받으면 사건 화면이 늦게 열리므로 저장한 체크섬과 크기를 사용한다.
    private MapFileDigest mapFileDigest(String itemKey, Supplier<TileBlobResponse> file) {
        Instant now = clock.instant();
        MapFileDigest saved = mapFileDigests.get(itemKey);
        if (saved != null && now.isBefore(saved.readAt().plus(MAP_FILE_DIGEST_TTL))) {
            return saved;
        }
        byte[] downloadableBytes = downloadableBytes(file.get());
        MapFileDigest digest =
                new MapFileDigest(prefixedSha256(downloadableBytes), downloadableBytes.length, now);
        // fixture 타일은 Backend 안에서 바로 만들어지므로 저장하지 않는다.
        if (!(tileService instanceof LocalTileService)) {
            mapFileDigests.put(itemKey, digest);
        }
        return digest;
    }

    private static byte[] downloadableBytes(TileBlobResponse blob) {
        byte[] bytes = blob.bytes();
        if (!"gzip".equalsIgnoreCase(blob.contentEncoding())) {
            return bytes;
        }
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
            return gzip.readAllBytes();
        } catch (IOException exception) {
            throw new TileUnavailableException();
        }
    }

    private List<MapAssetItem> mapAssetItems() {
        List<MapAssetItem> items = new ArrayList<>();
        items.add(
                MapAssetItem.builder()
                        .itemKey("style:" + MAP_STYLE_ID)
                        .itemType("STYLE")
                        .url("/tiles/styles/%s.json".formatted(MAP_STYLE_ID))
                        .build());
        // fixture 모드에서는 글꼴 요청이 거절된다. fixture 스타일에는 글자 레이어도 없다.
        if (tileService instanceof LocalTileService) {
            return items;
        }
        GLYPH_RANGES.forEach(range -> items.add(glyph(range)));
        return items;
    }

    private MapAssetItem glyph(String range) {
        String itemKey = "glyph:%s:%s".formatted(GLYPH_FONT_STACK, range);
        MapFileDigest digest =
                mapFileDigest(itemKey, () -> tileService.getGlyph(GLYPH_FONT_STACK, range));
        return MapAssetItem.builder()
                .itemKey(itemKey)
                .itemType("GLYPH")
                .url(
                        "/tiles/fonts/%s/%s.pbf"
                                .formatted(GLYPH_FONT_STACK.replace(" ", "%20"), range))
                .checksum(digest.checksum())
                .bytes(digest.bytes())
                .build();
    }

    private static List<BigDecimal> coordinate(Point point) {
        return List.of(BigDecimal.valueOf(point.getX()), BigDecimal.valueOf(point.getY()));
    }

    private static String prefixedSourceHash(String source) {
        return "sha256:" + sourceHash(source);
    }

    private static String prefixedSha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return "sha256:" + HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 digest is unavailable", exception);
        }
    }

    private static String sourceHash(String source) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(source.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 digest is unavailable", exception);
        }
    }

    private static String manifestHash(
            String incidentId,
            String overallSearchAreaId,
            long overallSearchAreaVersion,
            String sourceHash) {
        String source =
                incidentId
                        + "|"
                        + overallSearchAreaId
                        + "|"
                        + overallSearchAreaVersion
                        + "|"
                        + sourceHash;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(source.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 digest is unavailable", exception);
        }
    }

    private static String nextManifestId(String incidentDbId, int nextManifestVersion) {
        if (!INCIDENT_DB_ID.equals(incidentDbId)) {
            return manifestDbId("generated:" + incidentDbId + ":" + nextManifestVersion);
        }
        return manifestDbId(MANIFEST_ALIAS + "-rev-" + nextManifestVersion);
    }

    static OffsetDateTime serverNow() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    private static OffsetDateTime generatedManifestExpiresAt(OffsetDateTime serverTs) {
        return serverTs.plusHours(GENERATED_MANIFEST_TTL_HOURS);
    }

    private static String incidentDbId(String value) {
        return dbId(value, "incident");
    }

    private static String manifestDbId(String value) {
        return dbId(value, "offline_package_manifest");
    }

    private static String searchAreaDbId(String value) {
        return dbId(value, "search_area");
    }

    private static String dbId(String value, String namespace) {
        if (value == null || value.isBlank()) {
            return value;
        }
        String known = KNOWN_DB_IDS_BY_ALIAS.get(value);
        if (known != null) {
            return known;
        }
        if (isUuid(value)) {
            return value;
        }
        return derivedUuid(namespace, value);
    }

    private static String manifestPublicId(OfflinePackageManifestRecord manifest) {
        return manifest.id().toString();
    }

    private static boolean isUuid(String value) {
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static String derivedUuid(String namespace, String value) {
        String source = namespace + ":" + value;
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            String hex =
                    HexFormat.of()
                            .formatHex(digest.digest(source.getBytes(StandardCharsets.UTF_8)));
            return "%s-%s-%s-%s-%s"
                    .formatted(
                            hex.substring(0, 8),
                            hex.substring(8, 12),
                            hex.substring(12, 16),
                            hex.substring(16, 20),
                            hex.substring(20, 32));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("MD5 digest is unavailable", exception);
        }
    }

    private record TileSourceRange(String styleId, int minZ, int maxZ) {}

    private record MapFileDigest(String checksum, int bytes, Instant readAt) {}

    private record SourceSnapshot(
            IncidentRecord incident,
            MissingPersonRecord missingPerson,
            List<OperationalPeriodRow> operationalPeriods,
            OperationalPeriodRow currentOp,
            OverallSearchAreaResult overallSearchArea,
            List<SearchAreaRow> assignedAreas,
            List<MarkerServiceResponse> initialMarkers) {

        String manifestHashSource() {
            return String.join(
                    "|",
                    "incident:" + incident.getId() + ":" + incident.getVersion(),
                    "missing-person:" + missingPersonHash(),
                    "ops:" + operationalPeriodHash(),
                    "assigned:" + assignedAreaHash(),
                    "markers:" + markerHash(),
                    "overall:" + overallSearchArea.id() + ":" + overallSearchArea.version());
        }

        String missingPersonHash() {
            if (missingPerson == null) {
                return "none";
            }
            return String.join(
                    ":",
                    missingPerson.getIncidentId().toString(),
                    Objects.toString(missingPerson.getDisplayName(), ""),
                    Objects.toString(missingPerson.getPhotoObjectKey(), ""),
                    Objects.toString(missingPerson.getAppearanceText(), ""),
                    Objects.toString(missingPerson.getLastSeenLocationText(), ""),
                    Objects.toString(missingPerson.getLastSeenAt(), ""));
        }

        String operationalPeriodHash() {
            return operationalPeriods.stream()
                    .map(
                            op ->
                                    op.opId()
                                            + ":"
                                            + op.status()
                                            + ":"
                                            + op.sequenceNumber()
                                            + ":"
                                            + op.version())
                    .collect(Collectors.joining(","));
        }

        long maxOperationalPeriodVersion() {
            return operationalPeriods.stream()
                    .mapToLong(OperationalPeriodRow::version)
                    .max()
                    .orElse(0L);
        }

        String assignedAreaHash() {
            return assignedAreas.stream()
                    .map(area -> area.id() + ":" + area.status() + ":" + area.version())
                    .collect(Collectors.joining(","));
        }

        long maxAssignedAreaVersion() {
            return assignedAreas.stream().mapToLong(SearchAreaRow::version).max().orElse(0L);
        }

        String markerHash() {
            return initialMarkers.stream()
                    .map(
                            marker ->
                                    marker.getId()
                                            + ":"
                                            + marker.getStatus()
                                            + ":"
                                            + marker.getVersion())
                    .collect(Collectors.joining(","));
        }

        long maxMarkerVersion() {
            return initialMarkers.stream()
                    .mapToLong(MarkerServiceResponse::getVersion)
                    .max()
                    .orElse(0L);
        }
    }
}
