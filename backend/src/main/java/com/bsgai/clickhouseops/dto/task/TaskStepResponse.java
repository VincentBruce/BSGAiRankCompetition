package com.bsgai.clickhouseops.dto.task;

import tools.jackson.databind.JsonNode;

public record TaskStepResponse(
        int seq,
        String stepCode,
        String status,
        String failureReason,
        String target,
        JsonNode result,
        String startedAt,
        String finishedAt) {
}
