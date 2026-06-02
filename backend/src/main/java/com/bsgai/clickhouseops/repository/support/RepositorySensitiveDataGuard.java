package com.bsgai.clickhouseops.repository.support;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

public final class RepositorySensitiveDataGuard {

    private static final List<String> SENSITIVE_MARKERS =
            List.of("password", "secret", "token", "apikey", "api_key", "kubeconfig");

    private static final Pattern STACK_FRAME = Pattern.compile("(?m)^\\s*at [\\w.$]+\\(.+\\)$");

    private RepositorySensitiveDataGuard() {
    }

    public static void rejectJson(String columnName, JsonNode value) {
        if (value == null) {
            return;
        }
        String serialized = value.toString().toLowerCase(Locale.ROOT);
        if (SENSITIVE_MARKERS.stream().anyMatch(serialized::contains)) {
            throw new IllegalArgumentException(columnName + " must not contain sensitive data markers");
        }
    }

    public static void rejectFailureReason(String columnName, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        if (SENSITIVE_MARKERS.stream().anyMatch(lower::contains) || STACK_FRAME.matcher(value).find()) {
            throw new IllegalArgumentException(columnName + " must not contain sensitive data or stack traces");
        }
    }
}
