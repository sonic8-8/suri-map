package com.surimap.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.surimap.maparea.support.PostGisIntegrationTestSupport;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "spring.flyway.target=20261202.002")
class SearchAreaCompletedStatusMigrationTest extends PostGisIntegrationTestSupport {

    private static final String POLYGON = "POLYGON((127 37,127.001 37,127.001 37.001,127 37))";

    @Autowired private DataSource dataSource;

    @Test
    @DisplayName("수색 구역의 COMPLETED는 ACTIVE로 바뀌고 이력은 그대로 남으며 COMPLETED는 더 저장할 수 없다")
    void migration_turns_completed_areas_active_and_keeps_history() {
        // given: 직전 migration까지 적용한 DB에 완료 상태의 수색 구역과 그 이력이 있다.
        UUID opId = UUID.randomUUID();
        UUID completedAreaId = insertArea(opId, "TEAM", "COMPLETED");
        UUID cancelledAreaId = insertArea(opId, "UNIT", "CANCELLED");
        jdbcTemplate.update(
                """
        INSERT INTO search_area_history (
            id, search_area_id, change_type, previous_status, next_status,
            changed_by_account_id, changed_at)
        VALUES (gen_random_uuid(), ?, 'STATUS_CHANGED', 'ACTIVE', 'COMPLETED',
                gen_random_uuid(), now())
        """,
                completedAreaId);
        Map<String, Object> before = readArea(completedAreaId);

        // when: 실제 main Flyway migration을 적용한다.
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target("20261218.001")
                .load()
                .migrate();

        // then: 상태만 ACTIVE로 바뀌고 버전과 수정 시각, 취소 구역, 과거 이력은 그대로다.
        Map<String, Object> after = readArea(completedAreaId);
        assertThat(after.get("status")).isEqualTo("ACTIVE");
        assertThat(after.get("version")).isEqualTo(before.get("version"));
        assertThat(after.get("updated_at")).isEqualTo(before.get("updated_at"));
        assertThat(readArea(cancelledAreaId).get("status")).isEqualTo("CANCELLED");
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT next_status FROM search_area_history WHERE search_area_id = ?",
                                String.class,
                                completedAreaId))
                .isEqualTo("COMPLETED");

        // then: COMPLETED 상태는 더 저장할 수 없다.
        assertThatThrownBy(() -> insertArea(opId, "TEAM", "COMPLETED"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_search_area_status");
    }

    private UUID insertArea(UUID opId, String areaLevel, String status) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                """
        INSERT INTO search_area (
            id, operational_period_id, name, area_level, geometry, status, version,
            created_by_account_id, created_at, updated_at)
        VALUES (?, ?, '구역', ?, ST_GeomFromText(?, 4326), ?, 3,
                gen_random_uuid(), '2026-05-01T00:00:00Z', '2026-05-01T01:00:00Z')
        """,
                id,
                opId,
                areaLevel,
                POLYGON,
                status);
        return id;
    }

    private Map<String, Object> readArea(UUID id) {
        return jdbcTemplate.queryForMap(
                "SELECT status, version, updated_at FROM search_area WHERE id = ?", id);
    }
}
