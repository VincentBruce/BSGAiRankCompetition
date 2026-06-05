package com.bsgai.clickhouseops.dto.cluster;

public record PvcResourceResponse(
        String component,
        String name,
        String namespace,
        String phase,
        String capacity,
        String storageClass,
        String volumeName) {
}
