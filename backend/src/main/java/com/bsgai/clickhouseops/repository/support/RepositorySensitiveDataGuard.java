package com.bsgai.clickhouseops.repository.support;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

public final class RepositorySensitiveDataGuard {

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
    private static final List<String> SAFE_REFERENCE_FIELDS =
            List.of("credentialSecretName", "credentialSecretKey");

    private static final Pattern STACK_FRAME = Pattern.compile("(?m)^\\s*at [\\w.$]+\\(.+\\)$");
    private static final Pattern JDBC_URL = Pattern.compile("(?i)jdbc:[a-z0-9:_-]+://\\S+");
    private static final Pattern SQL_FRAGMENT = Pattern.compile(
            "(?is)(\\bSQL\\b\\s*\\[[^]]*]"
                    + "|\\bselect\\b\\s+.+\\bfrom\\b\\s+.+"
                    + "|\\binsert\\b\\s+\\binto\\b\\s+.+"
                    + "|\\bupdate\\b\\s+.+\\bset\\b\\s+.+"
                    + "|\\bdelete\\b\\s+\\bfrom\\b\\s+.+"
                    + "|\\bcreate\\b\\s+\\b(table|user|database)\\b\\s+.+"
                    + "|\\balter\\b\\s+\\b(table|user)\\b\\s+.+"
                    + "|\\bdrop\\b\\s+\\b(table|user|database)\\b\\s+.+"
                    + "|\\bwith\\b\\s+.+\\bselect\\b\\s+.+)");

    private RepositorySensitiveDataGuard() {
    }

    public static void rejectJson(String columnName, JsonNode value) {
        if (value == null) {
            return;
        }
        rejectJsonNode(columnName, value, null);
    }

    public static void rejectFailureReason(String columnName, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        if (SENSITIVE_MARKERS.stream().anyMatch(lower::contains)
                || STACK_FRAME.matcher(value).find()
                || JDBC_URL.matcher(value).find()
                || SQL_FRAGMENT.matcher(value).find()) {
            throw new IllegalArgumentException(columnName + " must not contain sensitive data or stack traces");
        }
    }

    private static void rejectJsonNode(String columnName, JsonNode node, String fieldName) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isObject()) {
            for (Map.Entry<String, JsonNode> entry : iterable(node.properties())) {
                rejectJsonFieldName(columnName, entry.getKey());
                rejectJsonNode(columnName, entry.getValue(), entry.getKey());
            }
            return;
        }
        if (node.isArray()) {
            node.values().forEach(child -> rejectJsonNode(columnName, child, fieldName));
            return;
        }
        if (node.isTextual()) {
            String text = node.asText();
            if ("credentialSecretKey".equals(fieldName) && "password".equals(text)) {
                return;
            }
            rejectFailureReason(columnName, text);
        }
    }

    private static void rejectJsonFieldName(String columnName, String fieldName) {
        if (SAFE_REFERENCE_FIELDS.contains(fieldName)) {
            return;
        }
        String lower = fieldName.toLowerCase(Locale.ROOT);
        if (SENSITIVE_MARKERS.stream().anyMatch(lower::contains)) {
            throw new IllegalArgumentException(columnName + " must not contain sensitive data markers");
        }
    }

    private static Iterable<Map.Entry<String, JsonNode>> iterable(Iterable<Map.Entry<String, JsonNode>> entries) {
        return entries;
    }
}
