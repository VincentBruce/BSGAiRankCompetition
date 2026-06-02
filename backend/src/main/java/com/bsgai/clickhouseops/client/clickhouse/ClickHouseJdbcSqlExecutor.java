package com.bsgai.clickhouseops.client.clickhouse;

import com.bsgai.clickhouseops.config.external.ClickHouseExternalProperties;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

public class ClickHouseJdbcSqlExecutor implements ClickHouseSqlExecutor {

    private final ClickHouseExternalProperties properties;

    public ClickHouseJdbcSqlExecutor(ClickHouseExternalProperties properties) {
        this.properties = properties;
    }

    @Override
    public List<ClickHouseRow> query(ClickHouseConnectionTarget target, String requestText) {
        validateTarget(target);
        validateRequestText(requestText);
        try (Connection connection = DriverManager.getConnection(target.jdbcUrl(), connectionProperties(target));
                Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(toQueryTimeoutSeconds());
            try (ResultSet resultSet = statement.executeQuery(requestText)) {
                return readRows(resultSet);
            }
        } catch (SQLException | RuntimeException exception) {
            throw ClickHouseExceptionMapper.map(exception);
        }
    }

    @Override
    public int update(ClickHouseConnectionTarget target, String requestText) {
        validateTarget(target);
        validateRequestText(requestText);
        try (Connection connection = DriverManager.getConnection(target.jdbcUrl(), connectionProperties(target));
                Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(toQueryTimeoutSeconds());
            return statement.executeUpdate(requestText);
        } catch (SQLException | RuntimeException exception) {
            throw ClickHouseExceptionMapper.map(exception);
        }
    }

    private List<ClickHouseRow> readRows(ResultSet resultSet) throws SQLException {
        ResultSetMetaData metaData = resultSet.getMetaData();
        int columnCount = metaData.getColumnCount();
        List<ClickHouseRow> rows = new ArrayList<>();
        while (resultSet.next()) {
            Map<String, Object> values = new LinkedHashMap<>();
            for (int column = 1; column <= columnCount; column++) {
                values.put(metaData.getColumnLabel(column), resultSet.getObject(column));
            }
            rows.add(new ClickHouseRow(Map.copyOf(values)));
        }
        return List.copyOf(rows);
    }

    private Properties connectionProperties(ClickHouseConnectionTarget target) {
        Properties jdbcProperties = ClickHouseJdbcSettingsBuilder.build(properties);
        if (target.username() != null && !target.username().isBlank()) {
            jdbcProperties.setProperty("user", target.username());
        }
        if (target.credential() != null && !target.credential().isBlank()) {
            jdbcProperties.setProperty("password", target.credential());
        }
        return jdbcProperties;
    }

    private void validateTarget(ClickHouseConnectionTarget target) {
        if (target == null || target.jdbcUrl() == null || target.jdbcUrl().isBlank()) {
            throw ClickHouseExceptionMapper.misconfigured("ClickHouse connection target is missing.");
        }
        if (!target.jdbcUrl().startsWith("jdbc:ch:") && !target.jdbcUrl().startsWith("jdbc:clickhouse:")) {
            throw ClickHouseExceptionMapper.misconfigured("ClickHouse connection target format is invalid.");
        }
    }

    private void validateRequestText(String requestText) {
        if (requestText == null || requestText.isBlank()) {
            throw ClickHouseExceptionMapper.misconfigured("ClickHouse request text is missing.");
        }
    }

    private int toQueryTimeoutSeconds() {
        long seconds = Math.max(1, properties.getQueryTimeout().toSeconds());
        return Math.toIntExact(seconds);
    }
}
