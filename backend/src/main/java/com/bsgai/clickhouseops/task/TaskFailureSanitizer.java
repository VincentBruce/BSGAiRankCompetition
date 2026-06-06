package com.bsgai.clickhouseops.task;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class TaskFailureSanitizer {

    static final String GENERIC_FAILURE_REASON = "Task failed";
    static final String TIMEOUT_FAILURE_REASON = "Task deadline exceeded";
    static final String INTERRUPTED_FAILURE_REASON = "Task interrupted before completion";
    static final String UNSUPPORTED_HANDLER_REASON = "Unsupported task handler";

    private static final int MAX_LENGTH = 1024;
    private static final List<String> SENSITIVE_MARKERS =
            List.of(
                    "password",
                    "secret",
                    "token",
                    "apikey",
                    "api_key",
                    "kubeconfig",
                    "private key",
                    "begin private key",
                    "aes key",
                    "aes_secret_key",
                    "jdbc credential");
    private static final Pattern STACK_FRAME = Pattern.compile("(?m)^\\s*at [\\w.$]+\\(.+\\)$");
    private static final Pattern JDBC_URL = Pattern.compile("(?i)jdbc:[a-z0-9:_-]+://\\S+");
    private static final Pattern SQL_FRAGMENT =
            Pattern.compile("(?is)(\\bSQL\\b\\s*\\[[^]]*]|\\b(select|insert|update|delete|create|alter|drop|with)\\b\\s+.+)");

    private TaskFailureSanitizer() {
    }

    static String sanitize(Throwable throwable) {
        if (throwable == null || throwable.getMessage() == null || throwable.getMessage().isBlank()) {
            return GENERIC_FAILURE_REASON;
        }
        return sanitize(throwable.getMessage());
    }

    static String sanitize(String raw) {
        if (raw == null || raw.isBlank()) {
            return GENERIC_FAILURE_REASON;
        }
        String trimmed = raw.strip();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (SENSITIVE_MARKERS.stream().anyMatch(lower::contains)
                || STACK_FRAME.matcher(trimmed).find()
                || JDBC_URL.matcher(trimmed).find()
                || SQL_FRAGMENT.matcher(trimmed).find()) {
            return GENERIC_FAILURE_REASON;
        }
        return trimmed.length() > MAX_LENGTH ? trimmed.substring(0, MAX_LENGTH) : trimmed;
    }
}
