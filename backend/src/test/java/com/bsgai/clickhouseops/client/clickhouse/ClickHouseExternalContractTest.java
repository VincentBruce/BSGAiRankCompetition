package com.bsgai.clickhouseops.client.clickhouse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.config.external.ClickHouseExternalProperties;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import org.junit.jupiter.api.Test;

class ClickHouseExternalContractTest {

    @Test
    void mapperClassifiesJdbcFailuresWithoutLeakingSql() {
        assertThat(ClickHouseExceptionMapper.map(new SQLTimeoutException("query timeout from external engine"))
                .getType()).isEqualTo(ExternalErrorType.TIMEOUT);
        assertThat(ClickHouseExceptionMapper.map(new SQLException("Authentication failed", "28000"))
                .getType()).isEqualTo(ExternalErrorType.AUTHENTICATION_FAILED);
        assertThat(ClickHouseExceptionMapper.map(new SQLException("permission denied", "42501"))
                .getType()).isEqualTo(ExternalErrorType.FORBIDDEN);
        assertThat(ClickHouseExceptionMapper.map(new ClickHouseInvalidResponseException("malformed response"))
                .getType()).isEqualTo(ExternalErrorType.INVALID_RESPONSE);

        ExternalSystemException unknown = ClickHouseExceptionMapper.map(
                new SQLException("Syntax error while executing SQL [contract statement body]"));
        assertThat(unknown.getType()).isEqualTo(ExternalErrorType.UNKNOWN);
        assertThat(unknown.getMessage().toLowerCase()).doesNotContain("contract statement body");
        assertThat(unknown.getCause()).isNull();
    }

    @Test
    void sqlExecutorRejectsMissingOrInvalidTargetsBeforeOpeningConnection() {
        ClickHouseJdbcSqlExecutor executor = new ClickHouseJdbcSqlExecutor(new ClickHouseExternalProperties());

        assertThatThrownBy(() -> executor.query(null, "contract_query"))
                .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                    assertThat(exception.getSystem()).isEqualTo(ExternalSystem.CLICKHOUSE);
                    assertThat(exception.getType()).isEqualTo(ExternalErrorType.MISCONFIGURED);
                    assertThat(exception.getCause()).isNull();
                    assertThat(exception.getMessage()).doesNotContain("contract_query");
                });

        ClickHouseConnectionTarget invalidTarget = new ClickHouseConnectionTarget("http://example.invalid", null, null);
        assertThatThrownBy(() -> executor.update(invalidTarget, "contract_update"))
                .isInstanceOfSatisfying(ExternalSystemException.class, exception ->
                        assertThat(exception.getType()).isEqualTo(ExternalErrorType.MISCONFIGURED));
    }

    @Test
    void jdbcSettingsBuilderCarriesTimeoutsWithoutConnectionTarget() {
        ClickHouseExternalProperties properties = new ClickHouseExternalProperties();

        assertThat(ClickHouseJdbcSettingsBuilder.build(properties))
                .containsEntry("connection_timeout", "5000")
                .containsEntry("socket_timeout", "30000");
    }

    @Test
    void connectionTargetToStringDoesNotExposeJdbcUrlOrCredential() {
        ClickHouseConnectionTarget target = new ClickHouseConnectionTarget(
                "jdbc:clickhouse://clickhouse-0.service.ns.svc.cluster.local:8123/default",
                "admin",
                "generated-password-value");

        assertThat(target.toString())
                .contains("jdbcUrl=<redacted>")
                .contains("credential=<redacted>")
                .doesNotContain("clickhouse-0.service")
                .doesNotContain("generated-password-value");
    }
}
