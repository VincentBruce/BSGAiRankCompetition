package com.bsgai.clickhouseops.controller;

import com.bsgai.clickhouseops.common.response.ApiResponse;
import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisDetailResponse;
import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisListResponse;
import com.bsgai.clickhouseops.dto.diagnosis.SubmitDiagnosisResponse;
import com.bsgai.clickhouseops.service.diagnosis.DiagnosisCommandService;
import com.bsgai.clickhouseops.service.diagnosis.DiagnosisReadService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api")
public class DiagnosisController {

    private final DiagnosisCommandService commandService;
    private final DiagnosisReadService readService;

    public DiagnosisController(DiagnosisCommandService commandService, DiagnosisReadService readService) {
        this.commandService = commandService;
        this.readService = readService;
    }

    @PostMapping("/clusters/{clusterId}/diagnoses")
    public ApiResponse<SubmitDiagnosisResponse> submit(@PathVariable @NotBlank String clusterId) {
        return ApiResponse.success(commandService.submit(clusterId));
    }

    @GetMapping("/clusters/{clusterId}/diagnoses")
    public ApiResponse<DiagnosisListResponse> list(
            @PathVariable @NotBlank String clusterId,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(readService.list(clusterId, page, size));
    }

    @GetMapping("/diagnoses/{diagnosisId}")
    public ApiResponse<DiagnosisDetailResponse> get(@PathVariable @NotBlank String diagnosisId) {
        return ApiResponse.success(readService.get(diagnosisId));
    }
}
