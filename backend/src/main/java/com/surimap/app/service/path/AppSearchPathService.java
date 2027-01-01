package com.surimap.app.service.path;

import com.surimap.app.service.path.request.SearchPathLifecycleAction;
import com.surimap.app.service.path.request.SearchPathPointServiceRequest;
import com.surimap.app.service.path.request.SearchPathPointsAppendServiceRequest;
import com.surimap.app.service.path.request.SearchPathStartServiceRequest;
import com.surimap.app.service.path.request.SearchPathStatusUpdateServiceRequest;
import com.surimap.app.service.path.response.SearchPathExcludedPointServiceResponse;
import com.surimap.app.service.path.response.SearchPathPointsAppendServiceResponse;
import com.surimap.app.service.path.response.SearchPathSegmentServiceResponse;
import com.surimap.app.service.path.response.SearchPathStartServiceResponse;
import com.surimap.app.service.path.response.SearchPathStatusUpdateServiceResponse;
import com.surimap.domain.path.GpsPoint;
import com.surimap.domain.path.MovementType;
import com.surimap.domain.path.MovementTypeSource;
import com.surimap.domain.path.SearchPath;
import com.surimap.domain.path.SearchPathApiException;
import com.surimap.domain.path.SearchPathEventPublisher;
import com.surimap.domain.path.SearchPathEventType;
import com.surimap.domain.path.SearchPathExcludedPoint;
import com.surimap.domain.path.SearchPathLifecycleEvent;
import com.surimap.domain.path.SearchPathMapper;
import com.surimap.domain.path.SearchPathSegment;
import com.surimap.domain.path.SearchPathStatus;
import com.surimap.domain.path.exception.SearchPathGuardException;
import com.surimap.domain.path.validation.GpsPointValidationResult;
import com.surimap.domain.path.validation.GpsPointValidationResult.GpsPointExclusionReason;
import com.surimap.domain.path.validation.GpsPointValidator;
import com.surimap.dutyshift.DutyShift;
import com.surimap.dutyshift.DutyShiftMapper;
import com.surimap.incident.lifecycle.IncidentLifecycleGuard;
import com.surimap.incident.lifecycle.IncidentLifecycleSnapshot;
import com.surimap.operationalperiod.query.CurrentOpResult;
import com.surimap.operationalperiod.query.OperationalPeriodQuery;
import com.surimap.sync.idempotency.IdempotentResponseCache;
import com.surimap.sync.idempotency.IdempotentResponseCache.ResponseMetadata;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AppSearchPathService {

    private static final double VEHICLE_MIN_SPEED = 5.0;
    private static final double FOOT_MIN_SPEED = 0.5;
    private static final double FOOT_MAX_SPEED = 2.5;
    private static final int SRID = 4326;
    private static final GeometryFactory GEOMETRY_FACTORY =
            new GeometryFactory(new PrecisionModel(PrecisionModel.FLOATING), SRID);

    private final OperationalPeriodQuery opQuery;
    private final SearchPathEventPublisher eventPublisher;
    private final SearchPathMapper searchPathMapper;
    private final DutyShiftMapper dutyShiftMapper;
    private final IdempotentResponseCache idempotentResponseCache;
    private final IncidentLifecycleGuard incidentLifecycleGuard;
    private final GpsPointValidator gpsPointValidator;

    public AppSearchPathService(
            OperationalPeriodQuery opQuery,
            SearchPathEventPublisher eventPublisher,
            SearchPathMapper searchPathMapper,
            DutyShiftMapper dutyShiftMapper,
            IdempotentResponseCache idempotentResponseCache,
            IncidentLifecycleGuard incidentLifecycleGuard,
            GpsPointValidator gpsPointValidator) {
        this.opQuery = opQuery;
        this.eventPublisher = eventPublisher;
        this.searchPathMapper = searchPathMapper;
        this.dutyShiftMapper = dutyShiftMapper;
        this.idempotentResponseCache = idempotentResponseCache;
        this.incidentLifecycleGuard = incidentLifecycleGuard;
        this.gpsPointValidator = gpsPointValidator;
    }

    @Transactional
    public SearchPathStartServiceResponse start(SearchPathStartServiceRequest request) {
        requireIdempotencyKey(request.getIdempotencyKey());
        requireIncidentAssignment(
                request.getIncidentId(), request.getAccountId(), SearchPathGuardException::new);
        return idempotentResponseCache.replayOrRun(
                "POST /api/search-paths",
                request.getIdempotencyKey(),
                request.getAccountId(),
                request,
                201,
                SearchPathStartServiceResponse.class,
                () -> SearchPathStartServiceResponse.from(startNewPath(request)),
                this::metadataForStart);
    }

    @Transactional
    public SearchPathStatusUpdateServiceResponse updateStatus(
            SearchPathStatusUpdateServiceRequest request) {
        requireIdempotencyKey(request.getIdempotencyKey());
        SearchPath current =
                searchPathMapper
                        .findPathMetadataForUpdate(request.getSearchPathId())
                        .orElseThrow(() -> new SearchPathGuardException("write_conflict"));
        requireIncidentAssignment(
                current.getIncidentId(), request.getAccountId(), SearchPathGuardException::new);
        return idempotentResponseCache.replayOrRun(
                "PATCH /api/search-paths/" + request.getSearchPathId(),
                request.getIdempotencyKey(),
                request.getAccountId(),
                request,
                200,
                SearchPathStatusUpdateServiceResponse.class,
                () -> SearchPathStatusUpdateServiceResponse.from(patchLoadedPath(current, request)),
                this::metadataForStatusUpdate);
    }

    @Transactional
    public SearchPathPointsAppendServiceResponse appendPoints(
            SearchPathPointsAppendServiceRequest request) {
        requireIdempotencyKey(request.getIdempotencyKey());
        requireIncidentAssignment(
                request.getIncidentId(), request.getAccountId(), SearchPathApiException::new);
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

    private void requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new SearchPathGuardException("write_conflict");
        }
    }

    // 저장된 응답을 돌려주기 전에도 회수되지 않은 사건 배정이 있는지 확인한다.
    private void requireIncidentAssignment(
            UUID incidentId, UUID accountId, Function<String, RuntimeException> rejection) {
        if (accountId == null) {
            throw rejection.apply("channel_not_allowed");
        }
        if (dutyShiftMapper.findActiveAssignmentId(incidentId, accountId).isEmpty()) {
            throw rejection.apply("police_phone_not_assigned");
        }
    }

    private SearchPath startNewPath(SearchPathStartServiceRequest request) {
        dutyShiftMapper.lockIncidentForRecord(request.getOpId());
        CurrentOpResult currentOp =
                opQuery.current(request.getIncidentId())
                        .orElseThrow(() -> new SearchPathGuardException("op_required"));
        // 수색 차수가 바뀐 줄 모르고 시작한 수색 경로도 받도록, 사건의 이전 수색 차수도 허용한다.
        if (!currentOp.opId().equals(request.getOpId())
                && opQuery.list(request.getIncidentId()).stream()
                        .noneMatch(op -> op.opId().equals(request.getOpId()))) {
            throw new SearchPathGuardException("op_mismatch");
        }
        incidentLifecycleGuard.requireOpenOrRecordedBeforeClose(
                request.getIncidentId(), request.getStartedAt());

        SearchPath path =
                persistStartedPath(
                        SearchPath.builder()
                                .id(
                                        request.getSearchPathId() == null
                                                ? UUID.randomUUID()
                                                : request.getSearchPathId())
                                .incidentId(request.getIncidentId())
                                .opId(request.getOpId())
                                .accountId(request.getAccountId())
                                .startedAt(request.getStartedAt())
                                .build());
        publish(path, SearchPathEventType.SEARCH_PATH_STARTED);

        return path;
    }

    private ResponseMetadata metadataForStart(SearchPathStartServiceResponse response) {
        return new ResponseMetadata(
                response.getId().toString(),
                response.getStatus().name(),
                response.getVersion(),
                response.getVersion());
    }

    private SearchPath patchLoadedPath(
            SearchPath current, SearchPathStatusUpdateServiceRequest request) {
        if (current.getAccountId() != null
                && !current.getAccountId().equals(request.getAccountId())) {
            throw new SearchPathGuardException("write_conflict");
        }
        IncidentLifecycleSnapshot incident =
                incidentLifecycleGuard.requireOpenOrRecordedBeforeClose(
                        current.getIncidentId(), request.getClientTs());
        if (current.getStatus() == SearchPathStatus.ENDED
                && (incident.isClosed() || isPreviousOp(current))) {
            return recordLatePreviousOpAction(current, request);
        }
        return transition(current, request);
    }

    // 수색 경로의 상태와 처음 끝난 시각은 그대로 둔다. 버전을 올려 같은 행동이 여러 번 와도 이력 ID가 겹치지 않게 했다.
    private SearchPath recordLatePreviousOpAction(
            SearchPath current, SearchPathStatusUpdateServiceRequest request) {
        dutyShiftMapper.lockIncidentForRecord(current.getOpId());
        incidentLifecycleGuard.requireOpenOrRecordedBeforeClose(
                current.getIncidentId(), request.getClientTs());
        dutyShiftMapper
                .findForRecord(current.getOpId(), request.getAccountId())
                .orElseThrow(() -> new SearchPathGuardException("police_phone_not_assigned"));
        long nextVersion = current.getVersion() + 1;
        Instant receivedAt = Instant.now();
        if (searchPathMapper.updatePathVersion(
                        current.getId(), current.getVersion(), nextVersion, receivedAt)
                == 0) {
            throw new SearchPathGuardException("write_conflict");
        }
        SearchPath recorded =
                current.toBuilder().version(nextVersion).updatedAt(receivedAt).build();
        persistLifecycleEvent(
                recorded, eventName(request.getAction()), request.getClientTs(), receivedAt);
        return recorded;
    }

    private ResponseMetadata metadataForStatusUpdate(
            SearchPathStatusUpdateServiceResponse response) {
        return new ResponseMetadata(
                response.getId().toString(),
                response.getStatus().name(),
                response.getVersion(),
                response.getVersion());
    }

    private SearchPath persistStartedPath(SearchPath path) {
        UUID accountId = path.getAccountId();
        DutyShift dutyShift =
                dutyShiftMapper
                        .findForRecord(path.getOpId(), accountId)
                        .orElseThrow(
                                () -> new SearchPathGuardException("police_phone_not_assigned"));
        if (!dutyShift.isEnded()
                && dutyShiftMapper.hasActiveInOtherOpenIncident(path.getIncidentId(), accountId)) {
            throw new SearchPathGuardException("write_conflict");
        }
        SearchPath persistedPath =
                path.toBuilder()
                        .dutyShiftId(dutyShift.getId())
                        .accountId(accountId)
                        .createdAt(path.getStartedAt())
                        .updatedAt(path.getStartedAt())
                        .build();
        if (dutyShift.isEnded()) {
            persistedPath = persistedPath.endWithEndedDutyShift(dutyShift.getEndedAt());
        }
        if (searchPathMapper.insertPath(persistedPath) == 0) {
            throw new SearchPathGuardException("write_conflict");
        }
        persistLifecycleEvent(path, "STARTED", path.getStartedAt(), Instant.now());
        return persistedPath;
    }

    private void publish(SearchPath path, SearchPathEventType eventType) {
        eventPublisher.publishLifecycle(path, eventType);
    }

    private boolean isPreviousOp(SearchPath path) {
        return opQuery.current(path.getIncidentId())
                .map(currentOp -> !currentOp.opId().equals(path.getOpId()))
                .orElse(false);
    }

    private SearchPath transition(
            SearchPath current, SearchPathStatusUpdateServiceRequest request) {
        SearchPathStatus nextStatus = nextStatus(current.getStatus(), request.getAction());
        Instant clientTs = request.getClientTs() == null ? Instant.now() : request.getClientTs();
        SearchPath patched =
                SearchPath.builder()
                        .id(current.getId())
                        .incidentId(current.getIncidentId())
                        .opId(current.getOpId())
                        .accountId(current.getAccountId())
                        .status(nextStatus)
                        .version(current.getVersion() + 1)
                        .startedAt(current.getStartedAt())
                        .endedAt(nextStatus == SearchPathStatus.ENDED ? clientTs : null)
                        .build();

        persistLifecycleTransition(patched, eventName(request.getAction()), clientTs);
        publish(patched, publishEventType(request.getAction()));

        return patched;
    }

    private void persistLifecycleEvent(
            SearchPath path, String eventType, Instant clientTs, Instant serverReceivedAt) {
        Instant safeClientTs = clientTs == null ? serverReceivedAt : clientTs;
        searchPathMapper.insertLifecycleEvent(
                SearchPathLifecycleEvent.builder()
                        .id(lifecycleEventId(path.getId(), eventType, path.getVersion()))
                        .searchPathId(path.getId())
                        .eventType(eventType)
                        .clientTs(safeClientTs)
                        .serverReceivedAt(serverReceivedAt)
                        .version(path.getVersion())
                        .createdAt(serverReceivedAt)
                        .build());
    }

    private SearchPathStatus nextStatus(
            SearchPathStatus currentStatus, SearchPathLifecycleAction action) {
        return switch (action) {
            case PAUSE -> {
                if (currentStatus != SearchPathStatus.RECORDING) {
                    throw new SearchPathGuardException("write_conflict");
                }
                yield SearchPathStatus.PAUSED;
            }
            case RESUME -> {
                if (currentStatus != SearchPathStatus.PAUSED) {
                    throw new SearchPathGuardException("write_conflict");
                }
                yield SearchPathStatus.RECORDING;
            }
            case END -> {
                if (currentStatus == SearchPathStatus.ENDED) {
                    throw new SearchPathGuardException("write_conflict");
                }
                yield SearchPathStatus.ENDED;
            }
        };
    }

    private void persistLifecycleTransition(SearchPath path, String eventType, Instant clientTs) {
        Instant updatedAt = Instant.now();
        searchPathMapper.updateLifecycleStatus(
                path.getId(),
                path.getStatus().name(),
                path.getEndedAt(),
                path.getVersion(),
                updatedAt);
        persistLifecycleEvent(path, eventType, clientTs, updatedAt);
    }

    private String eventName(SearchPathLifecycleAction action) {
        return switch (action) {
            case PAUSE -> "PAUSED";
            case RESUME -> "RESUMED";
            case END -> "ENDED";
        };
    }

    private SearchPathEventType publishEventType(SearchPathLifecycleAction action) {
        return switch (action) {
            case PAUSE -> SearchPathEventType.SEARCH_PATH_PAUSED;
            case RESUME -> SearchPathEventType.SEARCH_PATH_RESUMED;
            case END -> SearchPathEventType.SEARCH_PATH_ENDED;
        };
    }

    private UUID lifecycleEventId(UUID pathId, String eventType, long version) {
        String seed = "search-path-lifecycle:%s:%s:%d".formatted(pathId, eventType, version);
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    private SearchPathPointsAppendServiceResponse appendPointsOnce(
            SearchPathPointsAppendServiceRequest request) {
        UUID accountId = request.getAccountId();
        dutyShiftMapper.lockIncidentForRecord(request.getOpId());
        IncidentLifecycleSnapshot incident =
                incidentLifecycleGuard.requireOpenOrRecordedBeforeClose(
                        request.getIncidentId(), earliestClientTs(request.getPoints()));
        GpsPointValidationResult validationResult =
                gpsPointValidator.validate(
                        toValidatorPoints(request.getPoints()),
                        request.getPoints().get(0).getClientTs().plusSeconds(20));

        List<GpsPoint> acceptedPoints =
                validationResult.getAcceptedPoints().stream()
                        .filter(point -> isRecordable(point, incident))
                        .toList();
        List<SearchPathExcludedPoint> excludedPoints =
                toExcludedPoints(
                        validationResult.getExcludedPoints().stream()
                                .filter(excluded -> isRecordable(excluded.getPoint(), incident))
                                .toList());
        DutyShift dutyShift =
                dutyShiftMapper
                        .findForRecord(request.getOpId(), accountId)
                        .orElseThrow(() -> new SearchPathApiException("police_phone_not_assigned"));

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
        if (path.getAccountId() != null && !accountId.equals(path.getAccountId())) {
            throw new SearchPathApiException("write_conflict");
        }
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
                .acceptedPointCount(acceptedPoints.size())
                .excludedPointCount(excludedPoints.size())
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

    private Instant earliestClientTs(List<SearchPathPointServiceRequest> points) {
        if (points.stream().anyMatch(point -> point.getClientTs() == null)) {
            return null;
        }
        return points.stream()
                .map(point -> point.getClientTs().toInstant())
                .min(Comparator.naturalOrder())
                .orElse(null);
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

    private boolean isRecordable(GpsPoint point, IncidentLifecycleSnapshot incident) {
        return incident.isOpen() || incident.closedAtOrAfter(point.getClientTs().toInstant());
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

    private SearchPath createPath(SearchPath path, DutyShift dutyShift) {
        if (!dutyShift.isEnded()
                && dutyShiftMapper.hasActiveInOtherOpenIncident(
                        path.getIncidentId(), path.getAccountId())) {
            throw new SearchPathApiException("write_conflict");
        }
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
                .map(AppSearchPathService::instant)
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
}
