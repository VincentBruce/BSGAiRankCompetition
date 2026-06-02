package com.bsgai.clickhouseops.client.common;

public class ExternalSystemException extends RuntimeException {

    private final ExternalSystem system;
    private final ExternalErrorType type;

    private ExternalSystemException(ExternalSystem system, ExternalErrorType type, String message) {
        super(ExternalExceptionSanitizer.sanitize(message), null);
        this.system = system;
        this.type = type;
    }

    public static ExternalSystemException of(ExternalSystem system, ExternalErrorType type, String message) {
        return new ExternalSystemException(system, type, message);
    }

    public static ExternalSystemException from(
            ExternalSystem system, ExternalErrorType type, String message, Throwable rawException) {
        String rawMessage = message;
        if ((rawMessage == null || rawMessage.isBlank()) && rawException != null) {
            rawMessage = rawException.getMessage();
        }
        return new ExternalSystemException(system, type, rawMessage);
    }

    public ExternalSystem getSystem() {
        return system;
    }

    public ExternalErrorType getType() {
        return type;
    }
}
