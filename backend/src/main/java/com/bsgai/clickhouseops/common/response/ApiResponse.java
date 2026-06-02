package com.bsgai.clickhouseops.common.response;

import com.bsgai.clickhouseops.common.tid.Tid;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record ApiResponse<T>(
        String time,
        String tid,
        T returnMessage,
        String returnCode) {

    private static final String SUCCESS_CODE = "0";

    public static <T> ApiResponse<T> success(T returnMessage) {
        return new ApiResponse<>(ResponseTime.now(), Tid.current(), returnMessage, SUCCESS_CODE);
    }

    public static ApiResponse<Object> error(ApiErrorCode errorCode, Object returnMessage) {
        return new ApiResponse<>(ResponseTime.now(), Tid.current(), returnMessage, errorCode.code());
    }
}
