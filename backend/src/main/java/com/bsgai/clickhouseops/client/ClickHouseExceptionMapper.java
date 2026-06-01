package com.bsgai.clickhouseops.client;

import java.sql.SQLException;
import java.sql.SQLTimeoutException;

public final class ClickHouseExceptionMapper {

    private ClickHouseExceptionMapper() {
    }

    public static ExternalSystemException map(Throwable exception) {
        if (exception instanceof ExternalSystemException externalSystemException) {
            return externalSystemException;
        }
        ExternalErrorType type = classify(exception);
        return ExternalSystemException.from(ExternalSystem.CLICKHOUSE, type, safeMessage(type), exception);
    }

    public static ExternalSystemException misconfigured(String message) {
        return ExternalSystemException.of(ExternalSystem.CLICKHOUSE, ExternalErrorType.MISCONFIGURED, message);
    }

    private static ExternalErrorType classify(Throwable exception) {
        if (exception instanceof ClickHouseInvalidResponseException) {
            return ExternalErrorType.INVALID_RESPONSE;
        }
        if (exception instanceof SQLTimeoutException || ExternalExceptionClassifier.isTimeout(exception)) {
            return ExternalErrorType.TIMEOUT;
        }
        if (ExternalExceptionClassifier.isUnavailable(exception)
                || ExternalExceptionClassifier.messageContains(exception, "connection refused")
                || ExternalExceptionClassifier.messageContains(exception, "host unavailable")) {
            return ExternalErrorType.UNAVAILABLE;
        }
        if (isSqlStateClass(exception, "28")
                || ExternalExceptionClassifier.messageContains(exception, "authentication")) {
            return ExternalErrorType.AUTHENTICATION_FAILED;
        }
        if (isSqlState(exception, "42501")
                || ExternalExceptionClassifier.messageContains(exception, "permission denied")
                || ExternalExceptionClassifier.messageContains(exception, "access denied")) {
            return ExternalErrorType.FORBIDDEN;
        }
        if (ExternalExceptionClassifier.isInvalidConfiguration(exception)) {
            return ExternalErrorType.MISCONFIGURED;
        }
        return ExternalErrorType.UNKNOWN;
    }

    private static boolean isSqlState(Throwable exception, String sqlState) {
        return exception instanceof SQLException sqlException && sqlState.equals(sqlException.getSQLState());
    }

    private static boolean isSqlStateClass(Throwable exception, String sqlStateClass) {
        return exception instanceof SQLException sqlException
                && sqlException.getSQLState() != null
                && sqlException.getSQLState().startsWith(sqlStateClass);
    }

    private static String safeMessage(ExternalErrorType type) {
        return "ClickHouse external call failed: " + type.name();
    }
}
