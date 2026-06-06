package com.bsgai.clickhouseops.service.diagnosis;

import java.util.List;

public interface ClusterHealthChecker {

    List<HealthCheckResult> check(HealthCheckRequest request);
}
