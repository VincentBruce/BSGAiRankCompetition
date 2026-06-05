package com.bsgai.clickhouseops.dto.cluster;

public record PodResourceResponse(
        String component,
        String name,
        String namespace,
        String phase,
        boolean ready,
        int restartCount,
        String nodeName,
        ReadinessReasonCode reasonCode) {
}
