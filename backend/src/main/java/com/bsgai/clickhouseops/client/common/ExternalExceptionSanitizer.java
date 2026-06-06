package com.bsgai.clickhouseops.client.common;

import java.util.Locale;
import java.util.regex.Pattern;

public final class ExternalExceptionSanitizer {

    private static final String DEFAULT_MESSAGE = "External system call failed.";
    private static final String REDACTED_MESSAGE = "External system call failed with redacted detail.";
    private static final Pattern STACK_FRAME = Pattern.compile("(?m)^\\s*at [\\w.$]+\\(.+\\)$");
    private static final Pattern JDBC_URL_WITH_USER_INFO =
            Pattern.compile("(?i)jdbc:[a-z0-9:_-]+://[^\\s/@:]+:[^\\s/@]+@[^\\s]+");
    private static final Pattern SQL_FRAGMENT =
            Pattern.compile("(?is)(\\bSQL\\b\\s*\\[[^]]*]|\\b(select|insert|update|delete|create|alter|drop|with)\\b\\s+.+)");

    private ExternalExceptionSanitizer() {
    }

    public static String sanitize(String message) {
        if (message == null || message.isBlank()) {
            return DEFAULT_MESSAGE;
        }

        String sanitized = STACK_FRAME.matcher(message).replaceAll("");
        sanitized = JDBC_URL_WITH_USER_INFO.matcher(sanitized).replaceAll("[redacted-jdbc-url]");
        sanitized = SQL_FRAGMENT.matcher(sanitized).replaceAll("[redacted-sql]");
        sanitized = sanitized.replaceAll("[\\r\\n\\t]+", " ").trim();

        String lower = sanitized.toLowerCase(Locale.ROOT);
        if (containsSensitiveMarker(lower) || lower.contains("redacted-sql") || lower.contains("redacted-jdbc-url")) {
            return REDACTED_MESSAGE;
        }
        if (sanitized.isBlank()) {
            return DEFAULT_MESSAGE;
        }
        return sanitized;
    }

    private static boolean containsSensitiveMarker(String value) {
        return value.contains("password")
                || value.contains("token")
                || value.contains("secret")
                || value.contains("apikey")
                || value.contains("api_key")
                || value.contains("kubeconfig")
                || value.contains("private key")
                || value.contains("begin private key")
                || value.contains("aes key")
                || value.contains("aes_secret_key")
                || value.contains("jdbc credential");
    }
}
