package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.client.kubernetes.KubernetesQuantityValidator;
import java.util.regex.Pattern;

public record ClusterCreateCommand(
        String name,
        String namespace,
        int clickHouseReplicas,
        String clickHouseCpu,
        String clickHouseMemory,
        String clickHouseDiskSize,
        String storageClass,
        boolean monitoringEnabled) {

    private static final Pattern DNS_LABEL = Pattern.compile("[a-z0-9]([-a-z0-9]*[a-z0-9])?");

    public ClusterCreateCommand {
        requireDnsLabel(name, "name", 39);
        requireDnsLabel(namespace, "namespace", 63);
        if (clickHouseReplicas != 2 && clickHouseReplicas != 3) {
            throw new IllegalArgumentException("clickHouseReplicas must be 2 or 3");
        }
        requireQuantity(clickHouseCpu, "clickHouseCpu");
        requireQuantity(clickHouseMemory, "clickHouseMemory");
        requireQuantity(clickHouseDiskSize, "clickHouseDiskSize");
        storageClass = normalizeNullable(storageClass);
    }

    private static void requireDnsLabel(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        if (value.length() > maxLength || !DNS_LABEL.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " must be a DNS-1123 label with length 1.." + maxLength);
        }
    }

    private static void requireQuantity(String value, String field) {
        if (!KubernetesQuantityValidator.isValid(value)) {
            throw new IllegalArgumentException(field + " must be a Kubernetes quantity");
        }
    }

    private static String normalizeNullable(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
