package com.surimap.app.service.offlinepackage.response;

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
public class OfflinePackageManifestServiceResponse {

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

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class IncidentMetadata {

        private String incidentId;
        private String status;
        private String packageContext;
        private String sourceFixture;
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
    }
}
