package com.bsgai.clickhouseops.exception;

public class BusinessException extends RuntimeException {

    private final ApiErrorCode errorCode;
    private final Object returnMessage;

    public BusinessException(ApiErrorCode errorCode) {
        super(errorCode.fallbackMessage(), null);
        this.errorCode = errorCode;
        this.returnMessage = null;
    }

    public BusinessException(ApiErrorCode errorCode, Object returnMessage) {
        super(errorCode.fallbackMessage(), null);
        this.errorCode = errorCode;
        this.returnMessage = returnMessage;
    }

    public ApiErrorCode errorCode() {
        return errorCode;
    }

    public Object returnMessage() {
        return returnMessage;
    }
}
