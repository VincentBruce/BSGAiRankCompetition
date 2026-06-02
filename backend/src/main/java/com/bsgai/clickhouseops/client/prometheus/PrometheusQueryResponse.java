package com.bsgai.clickhouseops.client.prometheus;

import tools.jackson.databind.JsonNode;

public record PrometheusQueryResponse(JsonNode body) {
}
