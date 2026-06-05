package com.bsgai.clickhouseops.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

public abstract class MySqlContainerSupport {

    static final String MYSQL_IMAGE = "mysql:8.4.9";

    private static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse(MYSQL_IMAGE).asCompatibleSubstituteFor("mysql"))
            .withDatabaseName("clickhouse_ops_test")
            .withUsername("test_user")
            .withPassword("test_pass");

    static {
        MYSQL.start();
    }

    @DynamicPropertySource
    static void registerMysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("clickhouse-ops.task.runtime.enabled", () -> "false");
    }
}
