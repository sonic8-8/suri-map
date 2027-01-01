package com.surimap.api.service.marker;

import com.surimap.api.service.marker.request.MarkerDeleteServiceRequest;
import com.surimap.api.service.marker.request.MarkerMutationLegacyRequestBody;
import com.surimap.api.service.marker.request.MarkerUpdateServiceRequest;
import com.surimap.api.service.marker.response.MarkerMutationServiceResponse;
import com.surimap.api.service.marker.response.MarkersServiceResponse;
import com.surimap.api.service.marker.response.MarkersServiceResponse.MarkerPhotoServiceResponse;
import com.surimap.api.service.marker.response.MarkersServiceResponse.MarkerServiceResponse;
import com.surimap.client.storage.ObjectStoragePort;
import com.surimap.domain.marker.Marker;
import com.surimap.domain.marker.MarkerMapper;
import com.surimap.domain.marker.MarkerMapper.AttachedPhotoRow;
import com.surimap.domain.marker.MarkerMutationService;
import com.surimap.domain.marker.MarkerStatus;
import com.surimap.domain.marker.MarkerType;
import com.surimap.global.auth.FieldWriteContext;
import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import com.surimap.sync.idempotency.IdempotentResponseCache;
import com.surimap.sync.idempotency.IdempotentResponseCache.ResponseMetadata;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MarkerService {

    private final MarkerMapper markerMapper;
    private final MarkerMutationService markerMutationService;
    private final IdempotentResponseCache idempotentResponseCache;

    private final ObjectProvider<ObjectStoragePort> objectStoragePort;

    public MarkerService(
            ObjectProvider<ObjectStoragePort> objectStoragePort,
            MarkerMapper markerMapper,
            MarkerMutationService markerMutationService,
            IdempotentResponseCache idempotentResponseCache) {
        this.objectStoragePort = objectStoragePort;
        this.markerMapper = markerMapper;
        this.markerMutationService = markerMutationService;
        this.idempotentResponseCache = idempotentResponseCache;
    }

    @Transactional
    public MarkerMutationServiceResponse update(MarkerUpdateServiceRequest request) {
        requireMarkerId(request == null ? null : request.getMarkerId());
        requireRequestVersion(request.getVersion());
        FieldWriteContext authentication = request.getAuthentication();
        requireWebAuthentication(authentication, request.getIdempotencyKey());
        return idempotentResponseCache.replayOrRun(
                "PATCH /api/markers/" + request.getMarkerId(),
                request.getIdempotencyKey(),
                authentication.accountId(),
                request,
                () ->
                        MarkerMutationLegacyRequestBody.formatUpdate(
                                request.getMarkerId(),
                                request.getVersion(),
                                request.getLocation(),
                                request.getMemo(),
                                request.getType()),
                200,
                MarkerMutationServiceResponse.class,
                () -> updateMarker(request),
                this::metadataFor);
    }

    private MarkerMutationServiceResponse updateMarker(MarkerUpdateServiceRequest request) {
        return MarkerMutationServiceResponse.from(
                markerMutationService.update(
                        request.getMarkerId(),
                        request.getAuthentication().accountId(),
                        Marker::isReferenceMarker,
                        request.getVersion(),
                        request.getType(),
                        request.getLocation(),
                        request.getMemo(),
                        null));
    }

    @Transactional
    public MarkerMutationServiceResponse delete(MarkerDeleteServiceRequest request) {
        requireMarkerId(request == null ? null : request.getMarkerId());
        requireRequestVersion(request.getVersion());
        FieldWriteContext authentication = request.getAuthentication();
        requireWebAuthentication(authentication, request.getIdempotencyKey());
        return idempotentResponseCache.replayOrRun(
                "DELETE /api/markers/" + request.getMarkerId(),
                request.getIdempotencyKey(),
                authentication.accountId(),
                request,
                () ->
                        MarkerMutationLegacyRequestBody.formatDelete(
                                request.getMarkerId(), request.getVersion(), request.getReason()),
                200,
                MarkerMutationServiceResponse.class,
                () -> deleteMarker(request),
                this::metadataFor);
    }

    private MarkerMutationServiceResponse deleteMarker(MarkerDeleteServiceRequest request) {
        return MarkerMutationServiceResponse.from(
                markerMutationService.delete(
                        request.getMarkerId(),
                        request.getAuthentication().accountId(),
                        Marker::isReferenceMarker,
                        request.getVersion(),
                        null));
    }

    private void requireMarkerId(UUID markerId) {
        if (markerId == null) {
            throw new BusinessException(ErrorCode.WRITE_CONFLICT);
        }
    }

    private void requireRequestVersion(Long version) {
        if (version == null || version <= 0) {
            throw new BusinessException(ErrorCode.WRITE_CONFLICT);
        }
    }

    private void requireWebAuthentication(FieldWriteContext authentication, String idempotencyKey) {
        if (authentication == null) {
            throw new BusinessException(ErrorCode.INCIDENT_ACCESS_DENIED);
        }
        if (!"WEB".equals(authentication.channel())) {
            throw new BusinessException(ErrorCode.CHANNEL_NOT_ALLOWED);
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(ErrorCode.WRITE_CONFLICT);
        }
    }

    private ResponseMetadata metadataFor(MarkerMutationServiceResponse response) {
        return new ResponseMetadata(
                response.getId().toString(),
                response.getStatus(),
                response.getVersion(),
                response.getVersion());
    }

    @Transactional(readOnly = true)
    public MarkersServiceResponse list(UUID incidentId, UUID opId, String type, String status) {
        MarkerType markerType = parseType(type);
        MarkerStatus markerStatus = parseStatus(status);
        Objects.requireNonNull(incidentId, "incidentId must not be null");
        List<Marker> markers =
                markerMapper.findByIncident(incidentId, opId, markerType, markerStatus);
        if (markers.isEmpty()) {
            return MarkersServiceResponse.builder()
                    .incidentId(incidentId)
                    .markers(List.of())
                    .build();
        }

        Map<UUID, List<MarkerPhotoServiceResponse>> photosByMarkerId = loadAttachedPhotos(markers);
        return MarkersServiceResponse.builder()
                .incidentId(incidentId)
                .markers(
                        markers.stream()
                                .map(
                                        marker ->
                                                MarkerServiceResponse.from(
                                                        marker,
                                                        photosByMarkerId.getOrDefault(
                                                                marker.getId(), List.of())))
                                .toList())
                .build();
    }

    private Map<UUID, List<MarkerPhotoServiceResponse>> loadAttachedPhotos(List<Marker> markers) {
        List<UUID> markerIds = markers.stream().map(Marker::getId).toList();
        List<AttachedPhotoRow> photos =
                markerMapper.findAttachedPhotoSummariesByMarkerIds(markerIds);
        Map<UUID, List<MarkerPhotoServiceResponse>> photosByMarkerId = new HashMap<>();
        for (AttachedPhotoRow photo : photos) {
            photosByMarkerId
                    .computeIfAbsent(photo.markerId(), ignored -> new ArrayList<>())
                    .add(
                            MarkerPhotoServiceResponse.from(
                                    photo, generatePhotoViewUrl(photo.objectKey())));
        }
        return photosByMarkerId;
    }

    private String generatePhotoViewUrl(String objectKey) {
        ObjectStoragePort storagePort = objectStoragePort.getIfAvailable();
        if (storagePort == null) {
            return null;
        }
        try {
            return storagePort
                    .generatePresignedViewUrl(objectKey, ObjectStoragePort.DEFAULT_VIEW_TTL)
                    .orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private MarkerType parseType(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return MarkerType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw invalidFilter();
        }
    }

    private MarkerStatus parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return MarkerStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw invalidFilter();
        }
    }

    private BusinessException invalidFilter() {
        return new BusinessException(ErrorCode.INVALID_MARKER_FILTER);
    }
}
