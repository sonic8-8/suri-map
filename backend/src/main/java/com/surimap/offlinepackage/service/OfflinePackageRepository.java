package com.surimap.offlinepackage.service;

import com.surimap.api.service.marker.MarkerService;
import com.surimap.api.service.marker.response.MarkersServiceResponse;
import com.surimap.api.service.marker.response.MarkersServiceResponse.MarkerServiceResponse;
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
import com.surimap.offlinepackage.dto.OfflinePackageInstallationReportRequest;
import com.surimap.offlinepackage.dto.OfflinePackageManifestResponse;
import com.surimap.offlinepackage.dto.OfflinePackageManifestResponse.AssignedArea;
import com.surimap.offlinepackage.dto.OfflinePackageManifestResponse.IncidentMetadata;
import com.surimap.offlinepackage.dto.OfflinePackageManifestResponse.InitialMarker;
import com.surimap.offlinepackage.dto.OfflinePackageManifestResponse.MissingPerson;
import com.surimap.offlinepackage.dto.OfflinePackageManifestResponse.OperationalPeriod;
import com.surimap.offlinepackage.dto.OfflinePackageManifestResponse.OverallSearchArea;
import com.surimap.offlinepackage.dto.OfflinePackageManifestResponse.PackageItem;
import com.surimap.offlinepackage.dto.OfflinePackageManifestResponse.TileItem;
import com.surimap.offlinepackage.dto.TileBlobResponse;
import com.surimap.offlinepackage.exception.OfflinePackageApiException;
import com.surimap.offlinepackage.exception.TileUnavailableException;
import com.surimap.offlinepackage.query.OfflinePackageInstallationStatus;
import com.surimap.offlinepackage.repository.OfflinePackageInstallationRecord;
import com.surimap.offlinepackage.repository.OfflinePackageManifestRecord;
import com.surimap.offlinepackage.repository.OfflinePackageMapper;
import com.surimap.operationalperiod.query.OperationalPeriodQuery;
import com.surimap.operationalperiod.query.OperationalPeriodRow;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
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
    public static final String POLICE_PHONE_CODE = "dev-precinct-phone-01";
    public static final String POLICE_PHONE_ID = "00000000-0000-0000-0000-000000000101";
    public static final String INSTALLATION_ALIAS = "pkg-status-precinct-001";
    public static final String INSTALLATION_ID = "77777777-0000-4000-8000-000000000901";
    private static final long GENERATED_MANIFEST_TTL_HOURS = 6L;
    private static final String TILE_STYLE_ID = "osm-local";
    private static final int TILE_MIN_Z = 15;
    private static final int TILE_MAX_Z = 16;
    private static final String INCIDENT_DB_ID = INCIDENT_ID;
    private static final String OP_ALIAS = "op-precinct-001-op1";
    private static final String OP_DB_ID = "88888888-8888-8888-8888-888888880001";
    private static final String OVERALL_SEARCH_AREA_ALIAS = "osa-precinct-001";
    private static final String OVERALL_SEARCH_AREA_DB_ID = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbb0001";
    private static final String ASSIGNED_AREA_ALIAS = "area-precinct-a1";
    private static final String ASSIGNED_AREA_DB_ID = "cccccccc-cccc-cccc-cccc-cccccccc0001";
    private static final String MANIFEST_DB_ID = MANIFEST_ID;
    private static final String INSTALLATION_DB_ID = INSTALLATION_ID;
    private static final String PURGED_MANIFEST_HASH =
            "0000000000000000000000000000000000000000000000000000000000000000";
    private static final Map<String, String> KNOWN_DB_IDS_BY_ALIAS =
            Map.ofEntries(
                    Map.entry(INCIDENT_ALIAS, INCIDENT_DB_ID),
                    Map.entry(OP_ALIAS, OP_DB_ID),
                    Map.entry(OVERALL_SEARCH_AREA_ALIAS, OVERALL_SEARCH_AREA_DB_ID),
                    Map.entry("osa-precinct-001-v1", OVERALL_SEARCH_AREA_DB_ID),
                    Map.entry(ASSIGNED_AREA_ALIAS, ASSIGNED_AREA_DB_ID),
                    Map.entry(MANIFEST_ALIAS, MANIFEST_DB_ID),
                    Map.entry(INSTALLATION_ALIAS, INSTALLATION_DB_ID),
                    Map.entry(POLICE_PHONE_CODE, POLICE_PHONE_ID),
                    Map.entry("dev-precinct-cmd-phone-01", "00000000-0000-0000-0000-000000000201"),
                    Map.entry("dev-precinct-car-01", "50000000-0000-0000-0000-000000000001"),
                    Map.entry("dev-alpha-cmd-phone-01", "00000000-0000-0000-0000-000000000204"),
                    Map.entry("dev-alpha-phone-01", "00000000-0000-0000-0000-000000000205"),
                    Map.entry("dev-support-cmd-phone-01", "00000000-0000-0000-0000-000000000206"),
                    Map.entry("dev-support-car-01", "00000000-0000-0000-0000-000000000207"),
                    Map.entry("dev-support-phone-01", "00000000-0000-0000-0000-000000000208"));

    private final OfflinePackageMapper mapper;
    private final IncidentMapper incidentMapper;
    private final OperationalPeriodQuery operationalPeriodQuery;
    private final SearchAreaQuery searchAreaQuery;
    private final SearchAreaAssignmentQuery assignmentQuery;
    private final MarkerService markerService;
    private final TileService tileService;

    @Autowired
    public OfflinePackageRepository(
            OfflinePackageMapper mapper,
            ObjectProvider<IncidentMapper> incidentMapper,
            ObjectProvider<OperationalPeriodQuery> operationalPeriodQuery,
            ObjectProvider<SearchAreaQuery> searchAreaQuery,
            ObjectProvider<SearchAreaAssignmentQuery> assignmentQuery,
            ObjectProvider<MarkerService> markerService,
            ObjectProvider<TileService> tileService) {
        this(
                mapper,
                incidentMapper == null ? null : incidentMapper.getIfAvailable(),
                operationalPeriodQuery == null ? null : operationalPeriodQuery.getIfAvailable(),
                searchAreaQuery == null ? null : searchAreaQuery.getIfAvailable(),
                assignmentQuery == null ? null : assignmentQuery.getIfAvailable(),
                markerService == null ? null : markerService.getIfAvailable(),
                tileService == null ? null : tileService.getIfAvailable(LocalTileService::new));
    }

    private OfflinePackageRepository(
            OfflinePackageMapper mapper,
            IncidentMapper incidentMapper,
            OperationalPeriodQuery operationalPeriodQuery,
            SearchAreaQuery searchAreaQuery,
            SearchAreaAssignmentQuery assignmentQuery,
            MarkerService markerService,
            TileService tileService) {
        this.mapper = mapper;
        this.incidentMapper = incidentMapper;
        this.operationalPeriodQuery = operationalPeriodQuery;
        this.searchAreaQuery = searchAreaQuery;
        this.assignmentQuery = assignmentQuery;
        this.markerService = markerService;
        this.tileService = tileService == null ? new LocalTileService() : tileService;
    }

    // 배정 구역에는 요청한 계정에 배정된 구역만 담긴다. 업무폰 ID는 패키지 항목의 설치 상태를 찾을 때만 쓰인다.
    // 첫 버전의 행은 타일을 조회하기 전에 커밋되어야 하므로 이 메서드를 트랜잭션으로 묶지 않는다.
    // 커밋하지 않은 채 타일을 조회하면, 그동안 지휘관이 사건 전체 구역을 고쳐도 올릴 버전이 없다.
    // shortcut: 고친 도형이 커밋되기 직전에 첫 버전의 행이 커밋되고 도형까지 다시 읽히면 버전이 오르지 않는다. 실제로 생기면 두 요청에서 사건 행을 잠근다.
    public synchronized OfflinePackageManifestResponse manifest(
            String incidentId, String policePhoneId, UUID accountId) {
        String incidentDbId = incidentDbId(incidentId);
        String policePhoneDbId =
                policePhoneDbId(policePhoneId == null ? POLICE_PHONE_ID : policePhoneId);
        OfflinePackageManifestRecord current = mapper.findCurrentManifestByIncident(incidentDbId);
        if (current == null) {
            current = insertFirstManifest(incidentDbId, accountId);
        }
        if (PURGED_MANIFEST_HASH.equals(current.manifestHash())
                || (mapper.countActiveInstallationsByManifest(current.id().toString()) == 0
                        && mapper.countPurgedInstallationsByManifest(current.id().toString())
                                > 0)) {
            throw new OfflinePackageApiException("package_purged", HttpStatus.GONE);
        }
        // 첫 버전의 행을 넣기 전에 읽은 도형은 그사이 바뀌었을 수 있으므로 다시 읽는다.
        SourceSnapshot sourceSnapshot =
                sourceSnapshot(UUID.fromString(incidentDbId), accountId)
                        .orElseThrow(OfflinePackageRepository::manifestNotReady);
        return manifestFromSource(current, policePhoneDbId, sourceSnapshot);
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

    private OfflinePackageManifestResponse manifestFromSource(
            OfflinePackageManifestRecord record, String policePhoneDbId, SourceSnapshot source) {
        String incidentId = source.incident().getId().toString();
        String manifestId = manifestPublicId(record);
        PackageItemState itemState = itemStateFor(record.id().toString(), policePhoneDbId);
        return new OfflinePackageManifestResponse(
                manifestId,
                incidentId,
                record.manifestVersion(),
                record.expiresAt(),
                "sha256:" + record.manifestHash(),
                new IncidentMetadata(
                        incidentId,
                        source.incident().getStatus(),
                        "OPEN".equals(source.incident().getStatus()) ? "CURRENT" : "TERMINAL",
                        source.incident().getSourceIncidentId().toString()),
                missingPersonFromSource(source.missingPerson()),
                source.operationalPeriods().stream()
                        .map(
                                op ->
                                        new OperationalPeriod(
                                                op.opId().toString(),
                                                op.incidentId().toString(),
                                                op.sequenceNumber(),
                                                op.status(),
                                                op.version()))
                        .toList(),
                source.assignedAreas().stream()
                        .map(
                                area ->
                                        new AssignedArea(
                                                area.id().toString(),
                                                area.incidentId().toString(),
                                                area.opId().toString(),
                                                area.status(),
                                                area.version()))
                        .toList(),
                source.initialMarkers().stream()
                        .map(
                                marker ->
                                        new InitialMarker(
                                                marker.getId().toString(),
                                                marker.getIncidentId().toString(),
                                                marker.getOpId().toString(),
                                                coordinate(marker.getLocation()),
                                                marker.getStatus().name()))
                        .toList(),
                new OverallSearchArea(
                        source.overallSearchArea().id().toString(),
                        source.overallSearchArea().incidentId().toString(),
                        "OVERALL",
                        source.overallSearchArea().status(),
                        sourceHash(
                                "overall:"
                                        + source.overallSearchArea().id()
                                        + ":"
                                        + source.overallSearchArea().version()),
                        source.overallSearchArea().geometry().outerRing()),
                tileItems(source.overallSearchArea().geometry()),
                sourcePackageItems(itemState, manifestId, source));
    }

    private static MissingPerson missingPersonFromSource(MissingPersonRecord missingPerson) {
        if (missingPerson == null) {
            return null;
        }
        return new MissingPerson(
                missingPerson.getIncidentId().toString(),
                missingPerson.getDisplayName(),
                missingPerson.getPhotoObjectKey(),
                missingPerson.getAppearanceText(),
                missingPerson.getLastSeenLocationText(),
                missingPerson.getLastSeenAt() == null
                        ? null
                        : OffsetDateTime.ofInstant(missingPerson.getLastSeenAt(), ZoneOffset.UTC));
    }

    public synchronized OfflinePackageInstallationStatus saveStatus(
            String incidentId,
            OfflinePackageInstallationReportRequest request,
            OffsetDateTime serverTs) {
        String incidentDbId = incidentDbId(incidentId);
        String requestManifestDbId = manifestDbId(request.manifestId());
        String requestPolicePhoneDbId = policePhoneDbId(request.policePhoneId());
        OfflinePackageManifestRecord current = mapper.findCurrentManifestByIncident(incidentDbId);
        if (current == null
                || !current.id().toString().equals(requestManifestDbId)
                || current.manifestVersion() != request.manifestVersion()) {
            throw new OfflinePackageApiException("write_conflict", HttpStatus.CONFLICT);
        }
        if (PURGED_MANIFEST_HASH.equals(current.manifestHash())) {
            throw new OfflinePackageApiException("incident_closed", HttpStatus.CONFLICT);
        }
        OfflinePackageInstallationRecord record =
                OfflinePackageInstallationRecord.from(
                        installationIdForReport(requestManifestDbId, requestPolicePhoneDbId),
                        incidentDbId,
                        requestManifestDbId,
                        requestPolicePhoneDbId,
                        request,
                        serverTs);
        mapper.deleteInstallationForPhone(requestManifestDbId, requestPolicePhoneDbId);
        mapper.insertInstallation(record);
        return publicStatus(
                new OfflinePackageInstallationStatus(
                        record.id().toString(),
                        record.incidentId().toString(),
                        record.policePhoneId().toString(),
                        record.status(),
                        record.version(),
                        record.sequence(),
                        request.manifestVersion(),
                        current.manifestVersion(),
                        record.readyForOfflineUse()));
    }

    // 반환값은 STALE로 바뀐 설치 상태 수다.
    // 수색 구역 lock을 잡은 채 호출되므로, manifest()와 교착되지 않도록 이 객체의 lock은 잡지 않는다.
    public int staleReadyAndPartialForOverallAreaChange(
            String incidentId,
            String overallSearchAreaId,
            long overallSearchAreaVersion,
            String sourceHash) {
        String incidentDbId = incidentDbId(incidentId);
        String overallSearchAreaDbId = searchAreaDbId(overallSearchAreaId);
        OfflinePackageManifestRecord current = mapper.findCurrentManifestByIncident(incidentDbId);
        if (current == null) {
            return 0;
        }
        if (PURGED_MANIFEST_HASH.equals(current.manifestHash())) {
            return 0;
        }
        if (incidentMapper != null
                && incidentMapper
                        .findByIncidentId(UUID.fromString(incidentDbId))
                        .filter(incident -> !"OPEN".equals(incident.getStatus()))
                        .isPresent()) {
            return 0;
        }
        if (current.overallSearchAreaId().toString().equals(overallSearchAreaDbId)
                && current.overallSearchAreaVersion() >= overallSearchAreaVersion) {
            return 0;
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
        return mapper.markReadyAndPartialInstallationsStale(current.id().toString(), serverTs);
    }

    public synchronized long purgeIncidentPackage(UUID incidentId) {
        String incidentIdValue = incidentId.toString();
        long targetInstallationCount =
                mapper.countPurgeTargetInstallationsByIncident(incidentIdValue);
        long targetManifestCount =
                mapper.countPurgeTargetManifestsByIncident(incidentIdValue, PURGED_MANIFEST_HASH);
        OffsetDateTime purgedAt = OffsetDateTime.now(ZoneOffset.UTC);
        mapper.tombstoneInstallationsByIncident(incidentIdValue, purgedAt);
        mapper.sanitizeManifestPayloadsByIncident(incidentIdValue, PURGED_MANIFEST_HASH, purgedAt);
        return targetManifestCount + targetInstallationCount;
    }

    private PackageItemState itemStateFor(String manifestId, String policePhoneId) {
        if (policePhoneId == null || policePhoneId.isBlank()) {
            return PackageItemState.pending();
        }
        OfflinePackageInstallationRecord record =
                mapper.findInstallationForPhone(manifestId, policePhoneId);
        if (record == null) {
            return PackageItemState.pending();
        }
        if ("READY".equals(record.status())) {
            return PackageItemState.downloaded();
        }
        if (record.failedItemKeys().isEmpty()) {
            return PackageItemState.pending();
        }
        return PackageItemState.partial(new LinkedHashSet<>(record.failedItemKeys()));
    }

    private static List<PackageItem> sourcePackageItems(
            PackageItemState itemState, String manifestId, SourceSnapshot source) {
        List<PackageItem> items = new ArrayList<>();
        String incidentId = source.incident().getId().toString();
        items.add(
                item(
                        "incident:" + incidentId,
                        "INCIDENT_META",
                        itemState,
                        source.incident().getVersion(),
                        prefixedSourceHash(
                                "incident:" + incidentId + ":" + source.incident().getVersion())));
        items.add(
                item(
                        "missing-person:" + incidentId,
                        "MISSING_PERSON_CACHE",
                        itemState,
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
                        itemState,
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
                        itemState,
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
                        itemState,
                        source.maxMarkerVersion(),
                        prefixedSourceHash("initial-marker:" + source.markerHash())));
        items.add(
                item(
                        "overall-search-area:" + source.overallSearchArea().id(),
                        "OVERALL_SEARCH_AREA",
                        itemState,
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
                        itemState,
                        1L,
                        prefixedSourceHash("tile-manifest:" + manifestId)));
        return List.copyOf(items);
    }

    private static PackageItem item(
            String itemKey,
            String itemType,
            PackageItemState itemState,
            long sourceVersion,
            String sourceHash) {
        String status = itemState.statusOf(itemKey);
        return new PackageItem(itemKey, itemType, status, sourceVersion, sourceHash);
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
        return OverallSearchAreaTileCoverage.covering(
                        overallSearchArea, TILE_STYLE_ID, TILE_MIN_Z, TILE_MAX_Z)
                .stream()
                .map(tile -> tile(tile.styleId(), tile.z(), tile.x(), tile.y()))
                .toList();
    }

    private TileItem tile(String styleId, int z, int x, int y) {
        TileBlobResponse blob = tileService.getTile(styleId, z, x, y);
        byte[] downloadableBytes = downloadableBytes(blob);
        return new TileItem(
                "tile:%s:%d:%d:%d".formatted(styleId, z, x, y),
                styleId,
                z,
                x,
                y,
                "local://tiles/%s/%d/%d/%d.pbf".formatted(INCIDENT_ALIAS, z, x, y),
                prefixedSha256(downloadableBytes),
                downloadableBytes.length);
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

    private static OfflinePackageInstallationStatus publicStatus(
            OfflinePackageInstallationStatus status) {
        return new OfflinePackageInstallationStatus(
                installationPublicId(status.id()),
                incidentPublicId(status.incidentId()),
                policePhonePublicId(status.policePhoneId()),
                status.status(),
                status.version(),
                status.sequence(),
                status.manifestVersion(),
                status.activeManifestVersion(),
                status.readyForOfflineUse());
    }

    private static String incidentDbId(String value) {
        return dbId(value, "incident");
    }

    private static String manifestDbId(String value) {
        return dbId(value, "offline_package_manifest");
    }

    private static String installationDbId(String value) {
        return dbId(value, "offline_package_installation");
    }

    private static String installationIdForReport(String manifestDbId, String policePhoneDbId) {
        if (MANIFEST_DB_ID.equals(manifestDbId) && POLICE_PHONE_ID.equals(policePhoneDbId)) {
            return INSTALLATION_DB_ID;
        }
        return installationDbId(manifestDbId + ":" + policePhoneDbId);
    }

    private static String policePhoneDbId(String value) {
        return dbId(value, "police_phone");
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

    private static String incidentPublicId(String value) {
        return incidentDbId(value);
    }

    private static String installationPublicId(String value) {
        return installationDbId(value);
    }

    private static String policePhonePublicId(String value) {
        return policePhoneDbId(value);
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

    private record PackageItemState(boolean allDownloaded, Set<String> failedKeys) {

        static PackageItemState pending() {
            return new PackageItemState(false, Set.of());
        }

        static PackageItemState downloaded() {
            return new PackageItemState(true, Set.of());
        }

        static PackageItemState partial(Set<String> failedKeys) {
            return new PackageItemState(true, Set.copyOf(failedKeys));
        }

        String statusOf(String itemKey) {
            if (!allDownloaded) {
                return "PENDING";
            }
            return failedKeys.contains(itemKey) ? "FAILED" : "DOWNLOADED";
        }
    }
}
