package com.surimap.app.controller.marker.request;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.surimap.app.service.photo.request.MarkerCreatePhotoServiceRequest;
import java.time.Instant;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@JsonPropertyOrder({
    "photoId",
    "sizeBytes",
    "contentType",
    "width",
    "height",
    "checksumSha256",
    "clientTs"
})
public class MarkerCreatePhotoRequest {

    private UUID photoId;
    private long sizeBytes;
    private String contentType;
    private Integer width;
    private Integer height;
    private String checksumSha256;
    private Instant clientTs;

    @Builder
    private MarkerCreatePhotoRequest(
            UUID photoId,
            long sizeBytes,
            String contentType,
            Integer width,
            Integer height,
            String checksumSha256,
            Instant clientTs) {
        this.photoId = photoId;
        this.sizeBytes = sizeBytes;
        this.contentType = contentType;
        this.width = width;
        this.height = height;
        this.checksumSha256 = checksumSha256;
        this.clientTs = clientTs;
    }

    public MarkerCreatePhotoServiceRequest toServiceRequest() {
        return MarkerCreatePhotoServiceRequest.builder()
                .photoId(photoId)
                .sizeBytes(sizeBytes)
                .contentType(contentType)
                .width(width)
                .height(height)
                .checksumSha256(checksumSha256)
                .clientTs(clientTs)
                .build();
    }
}
