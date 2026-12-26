package com.surimap.app.controller.offlinepackage.response;

import com.surimap.app.service.offlinepackage.response.OfflinePackageManifestServiceResponse;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class OfflinePackageManifestResponse {

    private String manifestId;
    private String incidentId;
    private int manifestVersion;
    private OffsetDateTime expiresAt;
    private String packageHash;
    private IncidentMetadata incident;
    private MissingPerson missingPerson;
    private List<OperationalPeriod> operationalPeriods;
    private List<AssignedArea> assignedAreas;
    private List<InitialMarker> initialMarkers;
    private OverallSearchArea overallSearchArea;
    private List<TileItem> tileItems;
    private List<PackageItem> packageItems;
    private List<MapAssetItem> mapAssetItems;

    public static OfflinePackageManifestResponse from(
            OfflinePackageManifestServiceResponse response) {
        return OfflinePackageManifestResponse.builder()
                .manifestId(response.getManifestId())
                .incidentId(response.getIncidentId())
                .manifestVersion(response.getManifestVersion())
                .expiresAt(response.getExpiresAt())
                .packageHash(response.getPackageHash())
                .incident(IncidentMetadata.from(response.getIncident()))
                .missingPerson(
                        response.getMissingPerson() == null
                                ? null
                                : MissingPerson.from(response.getMissingPerson()))
                .operationalPeriods(
                        response.getOperationalPeriods().stream()
                                .map(OperationalPeriod::from)
                                .toList())
                .assignedAreas(
                        response.getAssignedAreas().stream().map(AssignedArea::from).toList())
                .initialMarkers(
                        response.getInitialMarkers().stream().map(InitialMarker::from).toList())
                .overallSearchArea(OverallSearchArea.from(response.getOverallSearchArea()))
                .tileItems(response.getTileItems().stream().map(TileItem::from).toList())
                .packageItems(response.getPackageItems().stream().map(PackageItem::from).toList())
                .mapAssetItems(
                        response.getMapAssetItems().stream().map(MapAssetItem::from).toList())
                .build();
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class IncidentMetadata {

        private String incidentId;
        private String status;
        private String packageContext;
        private String sourceFixture;

        private static IncidentMetadata from(
                OfflinePackageManifestServiceResponse.IncidentMetadata incident) {
            return IncidentMetadata.builder()
                    .incidentId(incident.getIncidentId())
                    .status(incident.getStatus())
                    .packageContext(incident.getPackageContext())
                    .sourceFixture(incident.getSourceFixture())
                    .build();
        }
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class MissingPerson {

        private String incidentId;
        private String displayName;
        private String photoObjectKey;
        private String appearanceText;
        private String lastSeenLocationText;
        private OffsetDateTime lastSeenAt;

        private static MissingPerson from(
                OfflinePackageManifestServiceResponse.MissingPerson missingPerson) {
            return MissingPerson.builder()
                    .incidentId(missingPerson.getIncidentId())
                    .displayName(missingPerson.getDisplayName())
                    .photoObjectKey(missingPerson.getPhotoObjectKey())
                    .appearanceText(missingPerson.getAppearanceText())
                    .lastSeenLocationText(missingPerson.getLastSeenLocationText())
                    .lastSeenAt(missingPerson.getLastSeenAt())
                    .build();
        }
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class OperationalPeriod {

        private String opId;
        private String incidentId;
        private int sequenceNumber;
        private String status;
        private long version;

        private static OperationalPeriod from(
                OfflinePackageManifestServiceResponse.OperationalPeriod period) {
            return OperationalPeriod.builder()
                    .opId(period.getOpId())
                    .incidentId(period.getIncidentId())
                    .sequenceNumber(period.getSequenceNumber())
                    .status(period.getStatus())
                    .version(period.getVersion())
                    .build();
        }
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class AssignedArea {

        private String areaId;
        private String incidentId;
        private String opId;
        private String status;
        private long version;

        private static AssignedArea from(OfflinePackageManifestServiceResponse.AssignedArea area) {
            return AssignedArea.builder()
                    .areaId(area.getAreaId())
                    .incidentId(area.getIncidentId())
                    .opId(area.getOpId())
                    .status(area.getStatus())
                    .version(area.getVersion())
                    .build();
        }
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class InitialMarker {

        private String markerId;
        private String incidentId;
        private String opId;
        private List<BigDecimal> coordinate;
        private String status;

        private static InitialMarker from(
                OfflinePackageManifestServiceResponse.InitialMarker marker) {
            return InitialMarker.builder()
                    .markerId(marker.getMarkerId())
                    .incidentId(marker.getIncidentId())
                    .opId(marker.getOpId())
                    .coordinate(marker.getCoordinate())
                    .status(marker.getStatus())
                    .build();
        }
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class OverallSearchArea {

        private String areaId;
        private String incidentId;
        private String areaLevel;
        private String status;
        private String overallAreaHash;
        private List<List<BigDecimal>> polygon;

        private static OverallSearchArea from(
                OfflinePackageManifestServiceResponse.OverallSearchArea area) {
            return OverallSearchArea.builder()
                    .areaId(area.getAreaId())
                    .incidentId(area.getIncidentId())
                    .areaLevel(area.getAreaLevel())
                    .status(area.getStatus())
                    .overallAreaHash(area.getOverallAreaHash())
                    .polygon(area.getPolygon())
                    .build();
        }
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class TileItem {

        private String itemKey;
        private String styleId;
        private int z;
        private int x;
        private int y;
        private String url;
        private String checksum;
        private int bytes;

        private static TileItem from(OfflinePackageManifestServiceResponse.TileItem tile) {
            return TileItem.builder()
                    .itemKey(tile.getItemKey())
                    .styleId(tile.getStyleId())
                    .z(tile.getZ())
                    .x(tile.getX())
                    .y(tile.getY())
                    .url(tile.getUrl())
                    .checksum(tile.getChecksum())
                    .bytes(tile.getBytes())
                    .build();
        }
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class MapAssetItem {

        private String itemKey;
        private String itemType;
        private String url;
        private String checksum;
        private Integer bytes;

        private static MapAssetItem from(OfflinePackageManifestServiceResponse.MapAssetItem item) {
            return MapAssetItem.builder()
                    .itemKey(item.getItemKey())
                    .itemType(item.getItemType())
                    .url(item.getUrl())
                    .checksum(item.getChecksum())
                    .bytes(item.getBytes())
                    .build();
        }
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class PackageItem {

        private String itemKey;
        private String itemType;
        private long sourceVersion;
        private String sourceHash;

        private static PackageItem from(OfflinePackageManifestServiceResponse.PackageItem item) {
            return PackageItem.builder()
                    .itemKey(item.getItemKey())
                    .itemType(item.getItemType())
                    .sourceVersion(item.getSourceVersion())
                    .sourceHash(item.getSourceHash())
                    .build();
        }
    }
}
