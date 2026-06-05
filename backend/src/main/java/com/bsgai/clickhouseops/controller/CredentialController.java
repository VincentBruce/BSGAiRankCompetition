package com.bsgai.clickhouseops.controller;

import com.bsgai.clickhouseops.common.response.ApiResponse;
import com.bsgai.clickhouseops.dto.credential.CredentialAuditListResponse;
import com.bsgai.clickhouseops.dto.credential.CredentialMetadataResponse;
import com.bsgai.clickhouseops.dto.credential.CredentialResetResponse;
import com.bsgai.clickhouseops.dto.credential.CredentialViewResponse;
import com.bsgai.clickhouseops.service.credential.CredentialCommandService;
import jakarta.validation.constraints.NotBlank;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/clusters/{clusterId}/credential")
public class CredentialController {

    private final CredentialCommandService credentialCommandService;

    public CredentialController(CredentialCommandService credentialCommandService) {
        this.credentialCommandService = credentialCommandService;
    }

    @GetMapping
    public ApiResponse<CredentialMetadataResponse> getCredential(@PathVariable @NotBlank String clusterId) {
        return ApiResponse.success(credentialCommandService.getCredential(clusterId));
    }

    @PostMapping("/view")
    public ApiResponse<CredentialViewResponse> view(@PathVariable @NotBlank String clusterId) {
        return ApiResponse.success(credentialCommandService.view(clusterId));
    }

    @PostMapping("/copy")
    public ApiResponse<CredentialViewResponse> copy(@PathVariable @NotBlank String clusterId) {
        return ApiResponse.success(credentialCommandService.copy(clusterId));
    }

    @PostMapping("/reset")
    public ApiResponse<CredentialResetResponse> reset(@PathVariable @NotBlank String clusterId) {
        return ApiResponse.success(credentialCommandService.reset(clusterId));
    }

    @GetMapping("/audits")
    public ApiResponse<CredentialAuditListResponse> listAudits(@PathVariable @NotBlank String clusterId) {
        return ApiResponse.success(credentialCommandService.listAudits(clusterId));
    }
}
