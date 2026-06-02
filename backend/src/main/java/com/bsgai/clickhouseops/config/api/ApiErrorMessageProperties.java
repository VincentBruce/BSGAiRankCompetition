package com.bsgai.clickhouseops.config.api;

import com.bsgai.clickhouseops.exception.ApiErrorCode;
import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "api.error")
public class ApiErrorMessageProperties {

    private final Map<String, String> messages = new HashMap<>();

    public Map<String, String> getMessages() {
        return messages;
    }

    public String messageFor(ApiErrorCode errorCode) {
        return messages.getOrDefault(errorCode.code(), errorCode.fallbackMessage());
    }
}
