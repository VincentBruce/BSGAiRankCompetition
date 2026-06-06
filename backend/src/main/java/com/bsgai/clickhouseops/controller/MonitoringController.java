package com.bsgai.clickhouseops.controller;

import com.bsgai.clickhouseops.common.response.ApiResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringSeriesResponse;
import com.bsgai.clickhouseops.dto.monitoring.MonitoringSummaryResponse;
import com.bsgai.clickhouseops.service.monitoring.MonitoringService;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/clusters/{clusterId}/monitoring")
public class MonitoringController {

    private final MonitoringService monitoringService;

    public MonitoringController(MonitoringService monitoringService) {
        this.monitoringService = monitoringService;
    }

    @GetMapping("/summary")
    public ApiResponse<MonitoringSummaryResponse> summary(
            @PathVariable @NotBlank String clusterId,
            @RequestParam(defaultValue = "5m") String window) {
        return ApiResponse.success(monitoringService.summary(clusterId, window));
    }

    @GetMapping("/series")
    public ApiResponse<MonitoringSeriesResponse> series(
            @PathVariable @NotBlank String clusterId,
            @RequestParam(defaultValue = "1h") String range) {
        return ApiResponse.success(monitoringService.series(clusterId, range));
    }
}
