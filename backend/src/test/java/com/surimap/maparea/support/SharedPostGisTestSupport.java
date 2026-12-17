package com.surimap.maparea.support;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

public final class SharedPostGisTestSupport {

    // 클래스가 끝날 때 중지하지 않고 테스트 JVM이 끝날 때 Ryuk로 정리한다.
    private static final PostgreSQLContainer<?> POSTGIS =
            new PostgreSQLContainer<>(
                            DockerImageName.parse("postgis/postgis:16-3.5")
                                    .asCompatibleSubstituteFor("postgres"))
                    .withDatabaseName("surimap")
                    .withUsername("surimap")
                    .withPassword("surimap");

    private SharedPostGisTestSupport() {}

    public static void registerDataSourceProperties(DynamicPropertyRegistry registry) {
        DriverManagerDataSource dataSource = createIsolatedDatabase();
        registry.add("spring.datasource.url", dataSource::getUrl);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.datasource.username", dataSource::getUsername);
        registry.add("spring.datasource.password", dataSource::getPassword);
    }

    public static synchronized DriverManagerDataSource createIsolatedDatabase() {
        if (!POSTGIS.isRunning()) {
            POSTGIS.start();
        }
        String databaseName = "surimap_" + UUID.randomUUID().toString().replace("-", "");
        DriverManagerDataSource adminDataSource =
                new DriverManagerDataSource(
                        POSTGIS.getJdbcUrl(), POSTGIS.getUsername(), POSTGIS.getPassword());
        // 고정 ID와 Flyway 적용 버전이 섞이지 않도록 컨텍스트나 마이그레이션 테스트마다 DB를 나눈다.
        new JdbcTemplate(adminDataSource).execute("CREATE DATABASE " + databaseName);
        return new DriverManagerDataSource(
                POSTGIS.getJdbcUrl().replace("/" + POSTGIS.getDatabaseName(), "/" + databaseName),
                POSTGIS.getUsername(),
                POSTGIS.getPassword());
    }
}
