package com.bsgai.clickhouseops.controller;

import com.bsgai.clickhouseops.common.response.ApiResponse;
import com.bsgai.clickhouseops.dto.cluster.scale.ScaleUpResponse;
import com.bsgai.clickhouseops.service.cluster.scale.ScaleUpCommandService;
import jakarta.validation.constraints.NotBlank;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/clusters")
public class ScaleUpController {

    private final ScaleUpCommandService commandService;

    public ScaleUpController(ScaleUpCommandService commandService) {
        this.commandService = commandService;
    }

    @PostMapping("/{clusterId}/scale-up")
    public ApiResponse<ScaleUpResponse> submit(@PathVariable @NotBlank String clusterId) {
        return ApiResponse.success(commandService.submit(clusterId));
    }
}
