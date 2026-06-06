package com.bsgai.clickhouseops.service.monitoring;

import com.bsgai.clickhouseops.dto.monitoring.MonitoringSeriesResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringSummaryResponse;

public interface MonitoringService {

    MonitoringSummaryResponse summary(String clusterId, String window);

    MonitoringSeriesResponse series(String clusterId, String range);
}
