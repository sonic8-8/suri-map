package com.surimap.api.service.path;

import com.surimap.api.service.path.request.SearchPathPointServiceRequest;
import com.surimap.api.service.path.request.SearchPathPointsAppendServiceRequest;
import com.surimap.api.service.path.request.SearchPathQueryServiceRequest;
import com.surimap.api.service.path.request.SearchPathSegmentCorrectionServiceRequest;
import com.surimap.api.service.path.response.SearchPathExcludedPointServiceResponse;
import com.surimap.api.service.path.response.SearchPathPointsAppendServiceResponse;
import com.surimap.api.service.path.response.SearchPathQueryRowServiceResponse;
import com.surimap.api.service.path.response.SearchPathQuerySegmentServiceResponse;
import com.surimap.api.service.path.response.SearchPathQueryServiceResponse;
import com.surimap.api.service.path.response.SearchPathSegmentCorrectionServiceResponse;
import com.surimap.api.service.path.response.SearchPathSegmentServiceResponse;
import com.surimap.domain.path.GpsPoint;
import com.surimap.domain.path.MovementType;
import com.surimap.domain.path.MovementTypeSource;
import com.surimap.domain.path.SearchPath;
import com.surimap.domain.path.SearchPathApiException;
import com.surimap.domain.path.SearchPathExcludedPoint;
import com.surimap.domain.path.SearchPathMapper;
import com.surimap.domain.path.SearchPathSegment;
import com.surimap.domain.path.SearchPathStatus;
import com.surimap.domain.path.validation.GpsPointValidationResult;
import com.surimap.domain.path.validation.GpsPointValidationResult.GpsPointExclusionReason;
import com.surimap.domain.path.validation.GpsPointValidator;
import com.surimap.dutyshift.DutyShift;
import com.surimap.dutyshift.DutyShiftMapper;
import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import com.surimap.global.event.SearchPathEventPublisher;
import com.surimap.incident.lifecycle.IncidentLifecycleGuard;
import com.surimap.incident.service.IncidentAccessService;
import com.surimap.sync.idempotency.IdempotentResponseCache;
import com.surimap.sync.idempotency.IdempotentResponseCache.ResponseMetadata;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SearchPathService {

    private static final double VEHICLE_MIN_SPEED = 5.0;
    private static final double FOOT_MIN_SPEED = 0.5;
    private static final double FOOT_MAX_SPEED = 2.5;
    private static final int SRID = 4326;
    private static final GeometryFactory GEOMETRY_FACTORY =
            new GeometryFactory(new PrecisionModel(PrecisionModel.FLOATING), SRID);

    private final SearchPathMapper searchPathMapper;
    private final DutyShiftMapper dutyShiftMapper;
    private final SearchPathEventPublisher eventPublisher;
    private final GpsPointValidator gpsPointValidator;
    private final IdempotentResponseCache idempotentResponseCache;
    private final IncidentAccessService incidentAccessService;
    private final IncidentLifecycleGuard incidentLifecycleGuard;

    public SearchPathService(
            SearchPathMapper searchPathMapper,
            DutyShiftMapper dutyShiftMapper,
            SearchPathEventPublisher eventPublisher,
            GpsPointValidator gpsPointValidator,
            IdempotentResponseCache idempotentResponseCache,
            IncidentAccessService incidentAccessService,
            IncidentLifecycleGuard incidentLifecycleGuard) {
        this.searchPathMapper = searchPathMapper;
        this.dutyShiftMapper = dutyShiftMapper;
        this.eventPublisher = eventPublisher;
        this.gpsPointValidator = gpsPointValidator;
        this.idempotentResponseCache = idempotentResponseCache;
        this.incidentAccessService = incidentAccessService;
        this.incidentLifecycleGuard = incidentLifecycleGuard;
    }

    // 기존 fetch-size 설정으로 JDBC 결과를 나눠 받도록 읽기 동안 트랜잭션을 유지한다.
    @Transactional(readOnly = true)
    public List<SearchPath> findAll() {
        return searchPathMapper.findAllPaths().stream()
                .map(this::assignSegmentPointRanges)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<SearchPath> findByQuery(UUID incidentId, UUID opId, UUID accountId) {
        return searchPathMapper.findPaths(incidentId, opId, accountId).stream()
                .map(this::assignSegmentPointRanges)
                .toList();
    }

    @Transactional
    public SearchPathPointsAppendServiceResponse appendPoints(
            SearchPathPointsAppendServiceRequest request) {
        requireIdempotencyKey(request.getIdempotencyKey());
        return idempotentResponseCache.replayOrRun(
                "POST /api/search-paths/batch",
                request.getIdempotencyKey(),
                request.getAccountId(),
                request,
                200,
                SearchPathPointsAppendServiceResponse.class,
                () -> appendPointsOnce(request),
                this::metadataForPointsAppend);
    }

    @Transactional(readOnly = true)
    public SearchPathQueryServiceResponse queryWithIncidentAccess(
            SearchPathQueryServiceRequest request) {
        incidentAccessService.requireIncidentAccess(
                request.getIncidentId(), request.getAuthentication());
        return query(request);
    }

    @Transactional(readOnly = true)
    public SearchPathQueryServiceResponse query(SearchPathQueryServiceRequest request) {
        List<SearchPathQueryRowServiceResponse> rows =
                findByQuery(request.getIncidentId(), request.getOpId(), request.getAccountId())
                        .stream()
                        .sorted(Comparator.comparing(SearchPath::getVersion).reversed())
                        .map(
                                path ->
                                        SearchPathQueryRowServiceResponse.builder()
                                                .id(path.getId())
                                                .incidentId(path.getIncidentId())
                                                .opId(path.getOpId())
                                                .dutyShiftId(path.getDutyShiftId())
                                                .accountId(path.getAccountId())
                                                .status(path.getStatus())
                                                .startedAt(path.getStartedAt())
                                                .endedAt(path.getEndedAt())
                                                .version(path.getVersion())
                                                .geometry(
                                                        path.getPoints().isEmpty()
                                                                ? toGeometry(path.getGeometry())
                                                                : toGeometry(path.getPoints()))
                                                .segments(
                                                        toQuerySegments(
                                                                path.getPoints(),
                                                                path.getSegments()))
                                                .excludedPoints(
                                                        path.getExcludedPoints().stream()
                                                                .map(
                                                                        SearchPathExcludedPointServiceResponse
                                                                                ::from)
                                                                .toList())
                                                .build())
                        .toList();
        return SearchPathQueryServiceResponse.builder().paths(rows).build();
    }

    // 같은 Idempotency-Key의 저장된 응답이 있어도 거절되도록, 사건 권한과 사건 종료 확인을 replayOrRun보다 앞에 두었다.
    // 사건 권한이 없는 계정이 사건의 종료 여부를 알 수 없도록, 사건 권한 확인을 사건 종료 확인보다 앞에 두었다.
    @Transactional
    public SearchPathSegmentCorrectionServiceResponse correctSegmentWithIncidentAccess(
            SearchPathSegmentCorrectionServiceRequest request) {
        SearchPathSegment segment = findSegment(parseSegmentId(request.getSearchPathSegmentId()));
        UUID incidentId =
                searchPathMapper
                        .findPathById(segment.getSearchPathId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.WRITE_CONFLICT))
                        .getIncidentId();
        if (!incidentAccessService.requireIncidentAccess(incidentId, request.getAuthentication())) {
            throw new BusinessException(ErrorCode.INCIDENT_CLOSED);
        }
        return correctSegment(request);
    }

    @Transactional
    public SearchPathSegmentCorrectionServiceResponse correctSegment(
            SearchPathSegmentCorrectionServiceRequest request) {
        requireIdempotencyKey(request.getIdempotencyKey());
        return idempotentResponseCache.replayOrRun(
                "PATCH /api/search-path-segments/" + request.getSearchPathSegmentId(),
                request.getIdempotencyKey(),
                request.getCorrectedByAccountId(),
                request,
                200,
                SearchPathSegmentCorrectionServiceResponse.class,
                () -> correctSegmentOnce(request),
                this::metadataForSegmentCorrection);
    }

    private SearchPath assignSegmentPointRanges(SearchPath record) {
        return record.toBuilder()
                .segments(segmentsFrom(record.getSegments(), record.getPoints()))
                .build();
    }

    private List<SearchPathSegment> segmentsFrom(
            List<SearchPathSegment> segments, List<GpsPoint> points) {
        if (points.isEmpty()) {
            return List.copyOf(segments);
        }
        int startIndex = 0;
        for (SearchPathSegment segment : segments) {
            SegmentIndexes indexes = segmentIndexes(segment, points, startIndex);
            segment.assignPointRange(
                    indexes.start(),
                    indexes.end(),
                    points.get(indexes.start()).getPointId(),
                    points.get(indexes.end()).getPointId());
            startIndex = indexes.end() + 1;
        }
        return segments.stream()
                .sorted(Comparator.comparingInt(SearchPathSegment::getStartIndex))
                .toList();
    }

    private SegmentIndexes segmentIndexes(
            SearchPathSegment segment, List<GpsPoint> points, int fallbackStart) {
        if (segment.getStartIndex() >= 0) {
            return new SegmentIndexes(segment.getStartIndex(), segment.getEndIndex());
        }
        Coordinate[] coordinates = effectiveCoordinates(segment);
        if (coordinates.length > 0 && !points.isEmpty()) {
            int maxStart = points.size() - coordinates.length;
            int preferredStart = Math.max(0, Math.min(fallbackStart, maxStart));
            for (int candidate = preferredStart; candidate <= maxStart; candidate++) {
                if (matches(points, candidate, coordinates)) {
                    return new SegmentIndexes(candidate, candidate + coordinates.length - 1);
                }
            }
            for (int candidate = 0; candidate < preferredStart; candidate++) {
                if (matches(points, candidate, coordinates)) {
                    return new SegmentIndexes(candidate, candidate + coordinates.length - 1);
                }
            }
        }
        int endIndex =
                coordinates.length == 0 ? fallbackStart : fallbackStart + coordinates.length - 1;
        return new SegmentIndexes(fallbackStart, Math.max(fallbackStart, endIndex));
    }

    private Coordinate[] effectiveCoordinates(SearchPathSegment segment) {
        if (segment.getGeometry() == null) {
            return new Coordinate[0];
        }
        Coordinate[] coordinates = segment.getGeometry().getCoordinates();
        if (coordinates.length == 2
                && sameCoordinate(coordinates[0], coordinates[1])
                && Objects.equals(segment.getStartedAt(), segment.getEndedAt())) {
            return new Coordinate[] {coordinates[0]};
        }
        return coordinates;
    }

    private static boolean sameCoordinate(GpsPoint point, Coordinate coordinate) {
        return Double.compare(point.getLon().doubleValue(), coordinate.x) == 0
                && Double.compare(point.getLat().doubleValue(), coordinate.y) == 0;
    }

    private static boolean sameCoordinate(Coordinate first, Coordinate second) {
        return Double.compare(first.x, second.x) == 0 && Double.compare(first.y, second.y) == 0;
    }

    private boolean matches(List<GpsPoint> points, int startIndex, Coordinate[] coordinates) {
        for (int i = 0; i < coordinates.length; i++) {
            if (!sameCoordinate(points.get(startIndex + i), coordinates[i])) {
                return false;
            }
        }
        return true;
    }

    private void requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new SearchPathApiException("write_conflict");
        }
    }

    private SearchPathPointsAppendServiceResponse appendPointsOnce(
            SearchPathPointsAppendServiceRequest request) {
        UUID accountId = request.getAccountId();
        if (accountId == null) {
            throw new SearchPathApiException("channel_not_allowed");
        }
        GpsPointValidationResult validationResult =
                gpsPointValidator.validate(
                        toValidatorPoints(request.getPoints()),
                        request.getPoints().get(0).getClientTs().plusSeconds(20));

        List<GpsPoint> acceptedPoints = validationResult.getAcceptedPoints();
        List<SearchPathExcludedPoint> excludedPoints =
                toExcludedPoints(validationResult.getExcludedPoints());
        DutyShift dutyShift =
                requireRecordDutyShift(request.getIncidentId(), request.getOpId(), accountId);

        SearchPath path =
                searchPathMapper
                        .findPathMetadataForUpdate(request.getPathId())
                        .orElseGet(
                                () ->
                                        createPath(
                                                SearchPath.builder()
                                                        .id(request.getPathId())
                                                        .incidentId(request.getIncidentId())
                                                        .opId(request.getOpId())
                                                        .accountId(accountId)
                                                        .build(),
                                                dutyShift));
        if (!Objects.equals(request.getOpId(), path.getOpId())) {
            throw new SearchPathApiException("op_mismatch");
        }
        if (accountId != null
                && path.getAccountId() != null
                && !accountId.equals(path.getAccountId())) {
            throw new SearchPathApiException("write_conflict");
        }
        // 이전 수색 차수의 수색 경로는 끝났어도 늦게 도착한 GPS를 저장한다. 수색 경로는 끝난 상태로 남는다.
        if (!dutyShift.isEnded() && path.getStatus() != SearchPathStatus.RECORDING) {
            throw new SearchPathApiException("write_conflict");
        }
        int pointOffset = searchPathMapper.findNextGpsPointOrder(path.getId());
        Geometry storedGeometry =
                pointOffset == 0
                        ? searchPathMapper
                                .findPathById(path.getId())
                                .map(SearchPath::getGeometry)
                                .orElse(null)
                        : null;
        if (pointOffset == 0 && storedGeometry != null && !storedGeometry.isEmpty()) {
            throw new SearchPathApiException("write_conflict");
        }

        List<SearchPathSegment> newSegments = autoSegments(acceptedPoints, pointOffset);
        SearchPathSegment lastSegment =
                newSegments.isEmpty()
                        ? null
                        : searchPathMapper.findLastSegment(path.getId()).orElse(null);

        long expectedVersion = path.getVersion();
        path.bumpVersion();
        Instant now = Instant.now();
        if (searchPathMapper.updatePathVersion(
                        path.getId(), expectedVersion, path.getVersion(), now)
                == 0) {
            throw new SearchPathApiException("write_conflict");
        }
        path = path.toBuilder().updatedAt(now).build();
        List<SearchPathSegment> persistedNewSegments =
                saveSegments(
                        path.getId(),
                        acceptedPoints,
                        pointOffset,
                        newSegments,
                        lastSegment,
                        path.getVersion(),
                        now);
        insertExcludedPoints(path.getId(), excludedPoints, now);
        if (!acceptedPoints.isEmpty()) {
            searchPathMapper.insertGpsPoints(path.getId(), pointOffset, acceptedPoints, now);
        }

        eventPublisher.publishPathAppended(path);

        return SearchPathPointsAppendServiceResponse.builder()
                .id(path.getId())
                .dutyShiftId(path.getDutyShiftId())
                .opId(path.getOpId())
                .accountId(path.getAccountId())
                .acceptedPointCount(validationResult.getAcceptedPoints().size())
                .excludedPointCount(validationResult.getExcludedPoints().size())
                .excludedPoints(
                        excludedPoints.stream()
                                .map(SearchPathExcludedPointServiceResponse::from)
                                .toList())
                .segments(
                        persistedNewSegments.stream()
                                .map(SearchPathSegmentServiceResponse::from)
                                .toList())
                .version(path.getVersion())
                .status(path.getStatus())
                .build();
    }

    private List<GpsPoint> toValidatorPoints(List<SearchPathPointServiceRequest> points) {
        return points.stream()
                .map(
                        p ->
                                GpsPoint.builder()
                                        .pointId(p.getPointId())
                                        .clientTs(p.getClientTs())
                                        .lon(p.getLon())
                                        .lat(p.getLat())
                                        .speedMps(p.getSpeedMps())
                                        .horizontalAccuracyM(p.getHorizontalAccuracyM())
                                        .locationProvider(p.getLocationProvider())
                                        .elapsedRealtimeNanos(p.getElapsedRealtimeNanos())
                                        .build())
                .toList();
    }

    private List<SearchPathExcludedPoint> toExcludedPoints(
            List<com.surimap.domain.path.validation.GpsPointValidationResult.ExcludedPoint>
                    points) {
        return points.stream()
                .map(
                        p ->
                                SearchPathExcludedPoint.builder()
                                        .pointId(p.getPoint().getPointId())
                                        .reason(qualityReason(p.getReason()))
                                        .clientTs(p.getPoint().getClientTs())
                                        .lon(p.getPoint().getLon())
                                        .lat(p.getPoint().getLat())
                                        .speedMps(p.getPoint().getSpeedMps())
                                        .horizontalAccuracyM(p.getPoint().getHorizontalAccuracyM())
                                        .locationProvider(p.getPoint().getLocationProvider())
                                        .elapsedRealtimeNanos(
                                                p.getPoint().getElapsedRealtimeNanos())
                                        .build())
                .toList();
    }

    private String qualityReason(GpsPointExclusionReason reason) {
        return switch (reason) {
            case LOW_ACCURACY -> "low_accuracy";
            case CLOCK_SKEW -> "clock_skew";
            case INVALID_SPEED -> "invalid_speed";
            case DISTANCE_JUMP -> "distance_jump";
            case OUT_OF_ORDER -> "out_of_order";
        };
    }

    private DutyShift requireRecordDutyShift(UUID incidentId, UUID opId, UUID accountId) {
        dutyShiftMapper.lockIncidentForRecord(opId);
        incidentLifecycleGuard.requireOpen(incidentId);
        return dutyShiftMapper
                .findForRecord(opId, accountId)
                .orElseThrow(() -> new SearchPathApiException("police_phone_not_assigned"));
    }

    private SearchPath createPath(SearchPath path, DutyShift dutyShift) {
        Instant now = Instant.now();
        Instant startedAt = startedAt(path, now);
        SearchPath persistedPath =
                path.toBuilder()
                        .dutyShiftId(dutyShift.getId())
                        .startedAt(startedAt)
                        .createdAt(path.getCreatedAt() == null ? startedAt : path.getCreatedAt())
                        .updatedAt(now)
                        .build();
        if (dutyShift.isEnded()) {
            persistedPath = persistedPath.endWithEndedDutyShift(dutyShift.getEndedAt());
        }

        if (searchPathMapper.insertPath(persistedPath) == 0) {
            throw new SearchPathApiException("write_conflict");
        }
        return persistedPath;
    }

    private Instant startedAt(SearchPath path, Instant fallback) {
        return path.getPoints().stream()
                .map(GpsPoint::getClientTs)
                .findFirst()
                .map(SearchPathService::instant)
                .orElse(path.getStartedAt() == null ? fallback : path.getStartedAt());
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private List<SearchPathSegment> autoSegments(List<GpsPoint> points, int pointOffset) {
        List<SearchPathSegment> segments = new ArrayList<>();
        if (points.isEmpty()) {
            return segments;
        }
        List<MovementType> perPoint = new ArrayList<>();
        for (GpsPoint point : points) {
            perPoint.add(classify(point));
        }

        int runStart = 0;
        while (runStart < perPoint.size()) {
            MovementType runType = perPoint.get(runStart);
            int runEnd = runStart;
            while (runEnd + 1 < perPoint.size() && perPoint.get(runEnd + 1) == runType) {
                runEnd++;
            }
            if ((runType == MovementType.VEHICLE || runType == MovementType.FOOT)
                    && (runEnd - runStart + 1) < 3) {
                for (int i = runStart; i <= runEnd; i++) {
                    perPoint.set(i, MovementType.UNKNOWN);
                }
            }
            runStart = runEnd + 1;
        }

        int start = 0;
        MovementType current = perPoint.get(0);
        for (int i = 1; i < perPoint.size(); i++) {
            MovementType next = perPoint.get(i);
            if (next != current) {
                segments.add(segment(points, start, i - 1, current, pointOffset));
                start = i;
                current = next;
            }
        }
        segments.add(segment(points, start, perPoint.size() - 1, current, pointOffset));
        return segments;
    }

    private MovementType classify(GpsPoint point) {
        double speed = point.getSpeedMps().doubleValue();
        if (speed >= VEHICLE_MIN_SPEED) {
            return MovementType.VEHICLE;
        }
        if (speed >= FOOT_MIN_SPEED && speed <= FOOT_MAX_SPEED) {
            return MovementType.FOOT;
        }
        return MovementType.UNKNOWN;
    }

    private SearchPathSegment segment(
            List<GpsPoint> points, int start, int end, MovementType type, int pointOffset) {
        return SearchPathSegment.builder()
                .movementType(type)
                .movementTypeSource(MovementTypeSource.AUTO)
                .startIndex(pointOffset + start)
                .endIndex(pointOffset + end)
                .startPointId(points.get(start).getPointId())
                .endPointId(points.get(end).getPointId())
                .build();
    }

    private List<SearchPathSegment> saveSegments(
            UUID pathId,
            List<GpsPoint> points,
            int pointOffset,
            List<SearchPathSegment> segments,
            SearchPathSegment lastSegment,
            long pathVersion,
            Instant now) {
        List<SearchPathSegment> persistedSegments = new ArrayList<>();
        for (SearchPathSegment segment : segments) {
            int startIndex = segment.getStartIndex() - pointOffset;
            int endIndex = segment.getEndIndex() - pointOffset;
            UUID segmentId = uuidSegmentId(pathId, segment);
            SearchPathSegment persistedSegment =
                    segment.toBuilder()
                            .id(segmentId)
                            .searchPathId(pathId)
                            .lastChangedPathVersion(pathVersion)
                            .geometry(lineString(points.subList(startIndex, endIndex + 1)))
                            .startedAt(instant(points.get(startIndex).getClientTs()))
                            .endedAt(instant(points.get(endIndex).getClientTs()))
                            .createdAt(
                                    segment.getCreatedAt() == null ? now : segment.getCreatedAt())
                            .updatedAt(now)
                            .build();
            persistedSegments.add(persistedSegment);
        }
        List<SearchPathSegment> savedSegments = new ArrayList<>();
        if (lastSegment != null
                && !persistedSegments.isEmpty()
                && lastSegment.canExtendWith(persistedSegments.get(0))) {
            long expectedSegmentVersion = lastSegment.getVersion();
            lastSegment.extendWith(persistedSegments.remove(0), pathVersion, now);
            if (searchPathMapper.updateSegmentExtension(lastSegment, expectedSegmentVersion) == 0) {
                throw new SearchPathApiException("write_conflict");
            }
            savedSegments.add(lastSegment);
        }
        if (!persistedSegments.isEmpty()) {
            searchPathMapper.insertSegments(persistedSegments);
        }
        savedSegments.addAll(persistedSegments);
        return List.copyOf(savedSegments);
    }

    private UUID uuidSegmentId(UUID pathId, SearchPathSegment segment) {
        if (segment.getId() != null) {
            return segment.getId();
        }
        String seed =
                "search-path-segment:%s:%d:%d"
                        .formatted(pathId, segment.getStartIndex(), segment.getEndIndex());
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    private LineString lineString(List<GpsPoint> points) {
        List<GpsPoint> sourcePoints =
                points.size() == 1 ? List.of(points.get(0), points.get(0)) : points;
        Coordinate[] coordinates =
                sourcePoints.stream()
                        .map(
                                point ->
                                        new Coordinate(
                                                point.getLon().doubleValue(),
                                                point.getLat().doubleValue()))
                        .toArray(Coordinate[]::new);
        LineString lineString = GEOMETRY_FACTORY.createLineString(coordinates);
        lineString.setSRID(SRID);
        return lineString;
    }

    private void insertExcludedPoints(
            UUID pathId, List<SearchPathExcludedPoint> excludedPoints, Instant now) {
        List<SearchPathExcludedPoint> persistedPoints = new ArrayList<>();
        for (SearchPathExcludedPoint point : excludedPoints) {
            SearchPathExcludedPoint persistedPoint =
                    point.toBuilder()
                            .id(
                                    point.getId() == null
                                            ? excludedPointId(pathId, point)
                                            : point.getId())
                            .searchPathId(pathId)
                            .createdAt(point.getCreatedAt() == null ? now : point.getCreatedAt())
                            .updatedAt(now)
                            .build();
            persistedPoints.add(persistedPoint);
        }
        if (!persistedPoints.isEmpty()) {
            searchPathMapper.insertExcludedPoints(persistedPoints);
        }
    }

    private UUID excludedPointId(UUID pathId, SearchPathExcludedPoint point) {
        String seed =
                "search-path-excluded-point:%s:%s:%s"
                        .formatted(pathId, point.getPointId(), point.getClientTs());
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    private ResponseMetadata metadataForPointsAppend(
            SearchPathPointsAppendServiceResponse response) {
        return new ResponseMetadata(
                response.getId().toString(),
                response.getStatus().name(),
                response.getVersion(),
                response.getVersion());
    }

    private List<List<Double>> toGeometry(List<GpsPoint> points) {
        return points.stream()
                .map(p -> List.of(p.getLon().doubleValue(), p.getLat().doubleValue()))
                .toList();
    }

    private List<List<Double>> toGeometry(Geometry geometry) {
        if (geometry == null) {
            return List.of();
        }
        return Arrays.stream(geometry.getCoordinates())
                .map(coordinate -> List.of(coordinate.x, coordinate.y))
                .toList();
    }

    private List<SearchPathQuerySegmentServiceResponse> toQuerySegments(
            List<GpsPoint> points, List<SearchPathSegment> segments) {
        if (points.isEmpty()) {
            return segments.stream().map(this::toPersistedQuerySegment).toList();
        }
        return segments.stream()
                .filter(segment -> hasValidPointRange(points, segment))
                .map(segment -> toQuerySegment(points, segment))
                .toList();
    }

    private SearchPathQuerySegmentServiceResponse toPersistedQuerySegment(
            SearchPathSegment segment) {
        return SearchPathQuerySegmentServiceResponse.builder()
                .id(segment.getId().toString())
                .version(segment.getVersion())
                .movementType(segment.getMovementType())
                .movementTypeSource(segment.getMovementTypeSource())
                .geometry(toGeometry(segment.getGeometry()))
                .startedAt(segment.getStartedAt().atOffset(ZoneOffset.UTC))
                .endedAt(segment.getEndedAt().atOffset(ZoneOffset.UTC))
                .correctedByAccountId(segment.getCorrectedByAccountId())
                .correctedAt(segment.getCorrectedAt())
                .build();
    }

    private boolean hasValidPointRange(List<GpsPoint> points, SearchPathSegment segment) {
        return segment.getStartIndex() >= 0
                && segment.getEndIndex() >= segment.getStartIndex()
                && segment.getEndIndex() < points.size();
    }

    private SearchPathQuerySegmentServiceResponse toQuerySegment(
            List<GpsPoint> points, SearchPathSegment segment) {
        List<GpsPoint> segmentPoints =
                points.subList(segment.getStartIndex(), segment.getEndIndex() + 1);
        return SearchPathQuerySegmentServiceResponse.builder()
                .id(segment.getId().toString())
                .version(segment.getVersion())
                .movementType(segment.getMovementType())
                .movementTypeSource(segment.getMovementTypeSource())
                .geometry(toGeometry(segmentPoints))
                .startedAt(segmentPoints.get(0).getClientTs())
                .endedAt(segmentPoints.get(segmentPoints.size() - 1).getClientTs())
                .correctedByAccountId(segment.getCorrectedByAccountId())
                .correctedAt(segment.getCorrectedAt())
                .build();
    }

    private UUID parseSegmentId(String segmentId) {
        try {
            return UUID.fromString(segmentId);
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new SearchPathApiException("write_conflict");
        }
    }

    private SearchPathSegment findSegment(UUID segmentId) {
        return searchPathMapper
                .findSegmentById(segmentId)
                .orElseThrow(() -> new SearchPathApiException("write_conflict"));
    }

    private SearchPathSegmentCorrectionServiceResponse correctSegmentOnce(
            SearchPathSegmentCorrectionServiceRequest request) {
        UUID segmentId = parseSegmentId(request.getSearchPathSegmentId());
        SearchPath owner =
                searchPathMapper
                        .findPathMetadataForUpdate(findSegment(segmentId).getSearchPathId())
                        .orElseThrow(() -> new SearchPathApiException("write_conflict"));
        // 잠금을 기다리는 동안 다른 요청이 좌표를 추가해 같은 구간이 늘어났을 수 있으므로, 잠근 뒤 최신 구간을 다시 읽는다.
        SearchPathSegment corrected = findSegment(segmentId);
        long expectedPathVersion = owner.getVersion();
        long expectedSegmentVersion = corrected.getVersion();
        Instant now = Instant.now();
        corrected.correct(
                request.getMovementType(),
                request.getCorrectedByAccountId(),
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC));
        owner.bumpVersion();
        corrected.recordPathChange(owner.getVersion());
        if (searchPathMapper.updatePathVersion(
                        owner.getId(), expectedPathVersion, owner.getVersion(), now)
                == 0) {
            throw new SearchPathApiException("write_conflict");
        }
        if (searchPathMapper.updateSegmentCorrection(corrected, expectedSegmentVersion, now) == 0) {
            throw new SearchPathApiException("write_conflict");
        }

        eventPublisher.publishSegmentUpdated(owner, corrected);
        return SearchPathSegmentCorrectionServiceResponse.from(corrected, owner.getOpId());
    }

    private ResponseMetadata metadataForSegmentCorrection(
            SearchPathSegmentCorrectionServiceResponse response) {
        return new ResponseMetadata(
                response.getId(),
                response.getMovementType().name(),
                response.getVersion(),
                response.getVersion());
    }

    private record SegmentIndexes(int start, int end) {}
}
