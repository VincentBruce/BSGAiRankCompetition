package com.bsgai.clickhouseops.dto.cluster;

public record LastOperationResponse(
        String taskId,
        String type,
        String status,
        String createdAt) {
}
