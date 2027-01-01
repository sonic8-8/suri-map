package com.surimap.domain.marker;

import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import com.surimap.global.geometry.GeoJsonPoint;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.locationtech.jts.geom.Point;
import org.springframework.stereotype.Service;

/** 웹과 앱에서 함께 쓰는 마커 수정과 삭제 흐름이다. 채널마다 다른 권한 조건은 changeable로 받는다. */
@Service
@RequiredArgsConstructor
public class MarkerMutationService {

    private final MarkerMapper markerMapper;
    private final MarkerAccessMapper markerAccessMapper;
    private final MarkerWriteAccessValidator markerWriteAccessValidator;
    private final MarkerEventPublisher markerEventPublisher;
    private final Clock clock;

    public Marker update(
            UUID markerId,
            UUID accountId,
            Predicate<Marker> changeable,
            long version,
            String type,
            GeoJsonPoint requestedLocation,
            String memo,
            Instant clientTs) {
        Marker marker = requireChangeableMarker(markerId, accountId, changeable, clientTs);
        // 기존 오류 우선순위인 버전 → 유형 → 좌표 → 메모 순서를 유지한다.
        marker.requireVersion(version);
        Marker.validateType(type);
        GeoJsonPoint location = resolveUpdateLocation(marker, requestedLocation);
        marker.update(version, type, location.toPoint(), memo);
        requireSingleRowUpdated(markerMapper.updateMarker(marker, version, clientTs));
        publish("MARKER_UPDATED", marker, marker.getMarkerType(), location);
        return marker;
    }

    public Marker delete(
            UUID markerId,
            UUID accountId,
            Predicate<Marker> changeable,
            long version,
            Instant clientTs) {
        Marker marker = requireChangeableMarker(markerId, accountId, changeable, clientTs);
        marker.delete(version);
        requireSingleRowUpdated(markerMapper.deleteMarker(marker, version, clientTs));
        publish("MARKER_DELETED", marker, null, null);
        return marker;
    }

    private Marker requireChangeableMarker(
            UUID markerId, UUID accountId, Predicate<Marker> changeable, Instant clientTs) {
        Marker marker =
                markerMapper
                        .findById(markerId)
                        .filter(saved -> !saved.isDeleted())
                        .orElseThrow(() -> new BusinessException(ErrorCode.INCIDENT_ACCESS_DENIED));
        markerWriteAccessValidator.validateIncidentAccess(
                markerAccessMapper.findWriteAccessData(
                        marker.getIncidentId(), marker.getOperationalPeriodId(), accountId),
                clientTs);
        if (!changeable.test(marker)) {
            throw new BusinessException(ErrorCode.INCIDENT_ACCESS_DENIED);
        }
        return marker;
    }

    private GeoJsonPoint resolveUpdateLocation(Marker marker, GeoJsonPoint requestedLocation) {
        if (requestedLocation == null) {
            return GeoJsonPoint.from(marker.getLocation());
        }
        GeoJsonPoint roundedLocation = requestedLocation.roundToSixDecimals();
        Point location = roundedLocation.toPoint();
        Marker.validateLocation(location);
        return roundedLocation;
    }

    private void requireSingleRowUpdated(int updated) {
        if (updated != 1) {
            throw new BusinessException(ErrorCode.WRITE_CONFLICT);
        }
    }

    private void publish(
            String eventType, Marker marker, String markerType, GeoJsonPoint location) {
        markerEventPublisher.publish(
                eventType,
                MarkerEventPayload.builder()
                        .id(marker.getId())
                        .incidentId(marker.getIncidentId())
                        .opId(marker.getOperationalPeriodId())
                        .status(marker.getStatus())
                        .version(marker.getVersion())
                        .type(markerType)
                        .location(location)
                        .serverTs(clock.instant())
                        .build());
    }
}
