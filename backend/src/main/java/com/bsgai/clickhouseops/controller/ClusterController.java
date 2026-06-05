package com.bsgai.clickhouseops.controller;

import com.bsgai.clickhouseops.common.response.ApiResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterDetailResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterEventsResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterListResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterResourcesResponse;
import com.bsgai.clickhouseops.dto.cluster.create.ClusterCreateResponse;
import com.bsgai.clickhouseops.dto.cluster.create.CreateClusterRequest;
import com.bsgai.clickhouseops.dto.cluster.delete.ClusterDeleteResponse;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.service.cluster.ClusterReadService;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateCommandService;
import com.bsgai.clickhouseops.service.cluster.delete.ClusterDeleteCommandService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/clusters")
public class ClusterController {

    private static final String ALLOWED_PHASES = "CREATING|RUNNING|DELETING|CREATE_FAILED|DELETE_FAILED";

    private final ClusterReadService clusterReadService;
    private final ClusterCreateCommandService clusterCreateCommandService;
    private final ClusterDeleteCommandService clusterDeleteCommandService;

    public ClusterController(
            ClusterReadService clusterReadService,
            ClusterCreateCommandService clusterCreateCommandService,
            ClusterDeleteCommandService clusterDeleteCommandService) {
        this.clusterReadService = clusterReadService;
        this.clusterCreateCommandService = clusterCreateCommandService;
        this.clusterDeleteCommandService = clusterDeleteCommandService;
    }

    @PostMapping
    public ApiResponse<ClusterCreateResponse> createCluster(@Valid @RequestBody CreateClusterRequest request) {
        return ApiResponse.success(clusterCreateCommandService.create(request));
    }

    @DeleteMapping("/{clusterId}")
    public ApiResponse<ClusterDeleteResponse> deleteCluster(@PathVariable @NotBlank String clusterId) {
        return ApiResponse.success(clusterDeleteCommandService.delete(clusterId));
    }

    @GetMapping
    public ApiResponse<ClusterListResponse> listClusters(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false)
                    @Pattern(regexp = ALLOWED_PHASES, message = "phase must be one of allowed lifecycle phases")
                    String phase,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(clusterReadService.listClusters(keyword, parsePhase(phase), page, size));
    }

    @GetMapping("/{clusterId}")
    public ApiResponse<ClusterDetailResponse> getCluster(@PathVariable String clusterId) {
        return ApiResponse.success(clusterReadService.getCluster(clusterId));
    }

    @GetMapping("/{clusterId}/resources")
    public ApiResponse<ClusterResourcesResponse> getResources(@PathVariable String clusterId) {
        return ApiResponse.success(clusterReadService.getResources(clusterId));
    }

    @GetMapping("/{clusterId}/events")
    public ApiResponse<ClusterEventsResponse> getEvents(
            @PathVariable String clusterId,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        return ApiResponse.success(clusterReadService.getEvents(clusterId, limit));
    }

    private ClusterLifecyclePhase parsePhase(String phase) {
        return phase == null || phase.isBlank() ? null : ClusterLifecyclePhase.valueOf(phase);
    }
}
