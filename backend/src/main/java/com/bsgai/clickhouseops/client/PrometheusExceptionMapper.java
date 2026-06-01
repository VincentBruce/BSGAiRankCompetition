package com.bsgai.clickhouseops.client;

import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;

public final class PrometheusExceptionMapper {

    private PrometheusExceptionMapper() {
    }

    public static ExternalSystemException map(Throwable exception) {
        if (exception instanceof ExternalSystemException externalSystemException) {
            return externalSystemException;
        }
        ExternalErrorType type = classify(exception);
        return ExternalSystemException.from(ExternalSystem.PROMETHEUS, type, safeMessage(type), exception);
    }

    public static ExternalSystemException misconfigured(String message) {
        return ExternalSystemException.of(ExternalSystem.PROMETHEUS, ExternalErrorType.MISCONFIGURED, message);
    }

    private static ExternalErrorType classify(Throwable exception) {
        if (ExternalExceptionClassifier.isTimeout(exception)) {
            return ExternalErrorType.TIMEOUT;
        }
        if (ExternalExceptionClassifier.isUnavailable(exception)) {
            return ExternalErrorType.UNAVAILABLE;
        }
        if (exception instanceof RestClientResponseException responseException) {
            return classifyHttpStatus(responseException.getStatusCode());
        }
        if (ExternalExceptionClassifier.hasCause(exception, JacksonException.class)) {
            return ExternalErrorType.INVALID_RESPONSE;
        }
        if (ExternalExceptionClassifier.isInvalidConfiguration(exception)) {
            return ExternalErrorType.MISCONFIGURED;
        }
        return ExternalErrorType.UNKNOWN;
    }

    private static ExternalErrorType classifyHttpStatus(HttpStatusCode statusCode) {
        return switch (statusCode.value()) {
            case 401 -> ExternalErrorType.AUTHENTICATION_FAILED;
            case 403 -> ExternalErrorType.FORBIDDEN;
            case 404 -> ExternalErrorType.NOT_FOUND;
            case 409 -> ExternalErrorType.CONFLICT;
            default -> ExternalErrorType.INVALID_RESPONSE;
        };
    }

    private static String safeMessage(ExternalErrorType type) {
        return "Prometheus external call failed: " + type.name();
    }
}
