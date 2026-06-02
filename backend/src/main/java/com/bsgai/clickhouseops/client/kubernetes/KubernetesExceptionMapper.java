package com.bsgai.clickhouseops.client.kubernetes;

import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalExceptionClassifier;
import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import io.fabric8.kubernetes.client.KubernetesClientException;

public final class KubernetesExceptionMapper {

    private KubernetesExceptionMapper() {
    }

    public static ExternalSystemException map(Throwable exception) {
        if (exception instanceof ExternalSystemException externalSystemException) {
            return externalSystemException;
        }
        return ExternalSystemException.from(
                ExternalSystem.KUBERNETES, classify(exception), safeMessage(classify(exception)), exception);
    }

    public static ExternalSystemException misconfigured(String message) {
        return ExternalSystemException.of(ExternalSystem.KUBERNETES, ExternalErrorType.MISCONFIGURED, message);
    }

    private static ExternalErrorType classify(Throwable exception) {
        if (ExternalExceptionClassifier.isTimeout(exception)) {
            return ExternalErrorType.TIMEOUT;
        }
        if (ExternalExceptionClassifier.isUnavailable(exception)) {
            return ExternalErrorType.UNAVAILABLE;
        }
        if (exception instanceof KubernetesClientException kubernetesException) {
            return switch (kubernetesException.getCode()) {
                case 401 -> ExternalErrorType.AUTHENTICATION_FAILED;
                case 403 -> ExternalErrorType.FORBIDDEN;
                case 404 -> ExternalErrorType.NOT_FOUND;
                case 409 -> ExternalErrorType.CONFLICT;
                default -> classifyByMessage(exception);
            };
        }
        if (ExternalExceptionClassifier.isInvalidConfiguration(exception)) {
            return ExternalErrorType.MISCONFIGURED;
        }
        return classifyByMessage(exception);
    }

    private static ExternalErrorType classifyByMessage(Throwable exception) {
        if (ExternalExceptionClassifier.messageContains(exception, "unauthorized")
                || ExternalExceptionClassifier.messageContains(exception, "authentication")) {
            return ExternalErrorType.AUTHENTICATION_FAILED;
        }
        return ExternalErrorType.UNKNOWN;
    }

    private static String safeMessage(ExternalErrorType type) {
        return "Kubernetes external call failed: " + type.name();
    }
}
