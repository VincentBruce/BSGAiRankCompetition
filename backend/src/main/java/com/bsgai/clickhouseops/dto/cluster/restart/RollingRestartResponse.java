package com.bsgai.clickhouseops.dto.cluster.restart;

public record RollingRestartResponse(
        String clusterId,
        String taskId,
        String type,
        String taskStatus,
        int unitCount) {
}
