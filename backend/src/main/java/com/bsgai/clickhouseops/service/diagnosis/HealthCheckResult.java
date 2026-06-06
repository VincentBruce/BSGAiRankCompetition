package com.bsgai.clickhouseops.service.diagnosis;

import tools.jackson.databind.JsonNode;

public record HealthCheckResult(
        String checkKey,
        HealthCheckStatus status,
        HealthCheckSource source,
        String reasonCode,
        JsonNode evidence) {
}
