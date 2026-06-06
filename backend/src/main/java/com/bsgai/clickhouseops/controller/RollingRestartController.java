package com.bsgai.clickhouseops.controller;

import com.bsgai.clickhouseops.common.response.ApiResponse;
import com.bsgai.clickhouseops.dto.cluster.restart.RollingRestartResponse;
import com.bsgai.clickhouseops.service.cluster.restart.RollingRestartCommandService;
import jakarta.validation.constraints.NotBlank;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/clusters")
public class RollingRestartController {

    private final RollingRestartCommandService commandService;

    public RollingRestartController(RollingRestartCommandService commandService) {
        this.commandService = commandService;
    }

    @PostMapping("/{clusterId}/rolling-restarts")
    public ApiResponse<RollingRestartResponse> submit(@PathVariable @NotBlank String clusterId) {
        return ApiResponse.success(commandService.submit(clusterId));
    }
}
