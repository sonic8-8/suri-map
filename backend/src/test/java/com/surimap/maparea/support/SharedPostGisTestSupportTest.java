package com.surimap.maparea.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
class SharedPostGisTestSupportTest {

    @Test
    @DisplayName("같은 PostGIS 서버를 사용해도 테스트 DB의 테이블과 데이터는 섞이지 않는다")
    void data_sources_share_server_and_isolate_databases() {
        JdbcTemplate first = new JdbcTemplate(SharedPostGisTestSupport.createIsolatedDatabase());
        JdbcTemplate second = new JdbcTemplate(SharedPostGisTestSupport.createIsolatedDatabase());

        first.execute("CREATE TABLE isolation_probe (id INTEGER PRIMARY KEY)");
        first.update("INSERT INTO isolation_probe VALUES (1)");

        assertThat(first.queryForObject("SELECT current_database()", String.class))
                .isNotEqualTo(second.queryForObject("SELECT current_database()", String.class));
        assertThat(first.queryForObject("SELECT pg_postmaster_start_time()", OffsetDateTime.class))
                .isEqualTo(
                        second.queryForObject(
                                "SELECT pg_postmaster_start_time()", OffsetDateTime.class));
        assertThat(second.queryForObject("SELECT to_regclass('isolation_probe')", String.class))
                .isNull();
        second.execute("CREATE TABLE isolation_probe (id INTEGER PRIMARY KEY)");
        second.update("INSERT INTO isolation_probe VALUES (1)");
        first.execute("TRUNCATE TABLE isolation_probe");
        assertThat(second.queryForObject("SELECT COUNT(*) FROM isolation_probe", Integer.class))
                .isEqualTo(1);
    }
}
