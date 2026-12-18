package com.surimap.offlinepackage.repository;

import java.time.OffsetDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface OfflinePackageMapper {

    void insertManifest(
            @Param("manifestId") String manifestId,
            @Param("incidentId") String incidentId,
            @Param("manifestVersion") int manifestVersion,
            @Param("operationalPeriodId") String operationalPeriodId,
            @Param("overallSearchAreaId") String overallSearchAreaId,
            @Param("overallSearchAreaVersion") long overallSearchAreaVersion,
            @Param("manifestHash") String manifestHash,
            @Param("expiresAt") OffsetDateTime expiresAt,
            @Param("createdAt") OffsetDateTime createdAt);

    OfflinePackageManifestRecord findCurrentManifestByIncident(
            @Param("incidentId") String incidentId);

    void insertNextManifestFrom(
            @Param("sourceManifestId") String sourceManifestId,
            @Param("newManifestId") String newManifestId,
            @Param("manifestVersion") int manifestVersion,
            @Param("overallSearchAreaId") String overallSearchAreaId,
            @Param("overallSearchAreaVersion") long overallSearchAreaVersion,
            @Param("manifestHash") String manifestHash,
            @Param("expiresAt") OffsetDateTime expiresAt,
            @Param("createdAt") OffsetDateTime createdAt);

    int sanitizeManifestPayloadsByIncident(
            @Param("incidentId") String incidentId,
            @Param("purgedManifestHash") String purgedManifestHash,
            @Param("updatedAt") OffsetDateTime updatedAt);
}
