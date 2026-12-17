package com.surimap.offlinepackage.fixture;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

// #70에서 고정 manifest 행을 넣던 서버 코드를 지웠다. 고정 manifest ID로 설치 보고를 보내는 테스트에서는 이 클래스로 그 행을 먼저 넣는다.
public final class OfflinePackageManifestDbFixtureSupport {

    private static final OffsetDateTime CREATED_AT = OfflinePackageInstallationFixtures.SERVER_TS;

    private OfflinePackageManifestDbFixtureSupport() {}

    public static void replaceWithFixedManifest(JdbcTemplate jdbcTemplate) {
        jdbcTemplate.update("DELETE FROM offline_package_installation");
        jdbcTemplate.update("DELETE FROM offline_package_manifest");
        jdbcTemplate.update(
                """
        INSERT INTO offline_package_manifest (
            id, incident_id, manifest_version, operational_period_id, overall_search_area_id,
            overall_search_area_version, manifest_hash, manifest_format_version, manifest_payload,
            expires_at, created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, 1, ?, 1, '{}', ?, ?, ?)
        """,
                UUID.fromString(OfflinePackageManifestFixtures.MANIFEST_ID),
                UUID.fromString(OfflinePackageManifestFixtures.INCIDENT_ID),
                OfflinePackageManifestFixtures.MANIFEST_VERSION,
                UUID.fromString(OfflinePackageManifestFixtures.OP_ID),
                UUID.fromString(OfflinePackageManifestFixtures.OVERALL_SEARCH_AREA_ID),
                "1".repeat(64),
                OfflinePackageManifestFixtures.EXPIRES_AT,
                CREATED_AT,
                CREATED_AT);
    }

    public static void insertInstallation(
            JdbcTemplate jdbcTemplate, String id, String policePhoneId, String status) {
        jdbcTemplate.update(
                """
        INSERT INTO offline_package_installation (
            id, offline_package_manifest_id, police_phone_id, status, total_item_count,
            completed_item_count, failed_item_count, version, created_at, updated_at
        ) VALUES (?, ?, ?, ?, 7, 5, 2, 1, ?, ?)
        """,
                UUID.fromString(id),
                UUID.fromString(OfflinePackageManifestFixtures.MANIFEST_ID),
                UUID.fromString(policePhoneId),
                status,
                CREATED_AT,
                CREATED_AT);
    }
}
