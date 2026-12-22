package com.surimap.api.service.path;

import com.surimap.api.service.path.request.SearchPathQueryServiceRequest;
import com.surimap.api.service.path.response.SearchPathExcludedPointServiceResponse;
import com.surimap.api.service.path.response.SearchPathQueryRowServiceResponse;
import com.surimap.api.service.path.response.SearchPathQuerySegmentServiceResponse;
import com.surimap.api.service.path.response.SearchPathQueryServiceResponse;
import com.surimap.domain.path.GpsPoint;
import com.surimap.domain.path.SearchPath;
import com.surimap.domain.path.SearchPathMapper;
import com.surimap.domain.path.SearchPathSegment;
import com.surimap.incident.service.IncidentAccessService;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SearchPathService {

    private final SearchPathMapper searchPathMapper;
    private final IncidentAccessService incidentAccessService;

    public SearchPathService(
            SearchPathMapper searchPathMapper, IncidentAccessService incidentAccessService) {
        this.searchPathMapper = searchPathMapper;
        this.incidentAccessService = incidentAccessService;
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

    private record SegmentIndexes(int start, int end) {}
}
