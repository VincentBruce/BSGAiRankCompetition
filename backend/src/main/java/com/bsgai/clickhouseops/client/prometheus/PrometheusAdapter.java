package com.bsgai.clickhouseops.client.prometheus;

import java.time.Duration;
import java.time.Instant;

public interface PrometheusAdapter {

    PrometheusQueryResponse instantQuery(String query);

    PrometheusQueryResponse rangeQuery(String query, Instant start, Instant end, Duration step);
}
