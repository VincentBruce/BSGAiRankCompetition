package com.bsgai.clickhouseops.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;

final class JdbcValues {

    private JdbcValues() {
    }

    static LocalDateTime localDateTime(ResultSet resultSet, String columnName) throws SQLException {
        Timestamp timestamp = resultSet.getTimestamp(columnName);
        if (timestamp == null) {
            throw new SQLException(columnName + " must not be null");
        }
        return timestamp.toLocalDateTime();
    }

    static LocalDateTime nullableLocalDateTime(ResultSet resultSet, String columnName) throws SQLException {
        Timestamp timestamp = resultSet.getTimestamp(columnName);
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }
}
