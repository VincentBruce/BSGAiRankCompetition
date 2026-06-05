package com.bsgai.clickhouseops.dto.cluster.create;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateClusterRequest(
        @NotBlank
        @Size(min = 1, max = 39)
        @Pattern(regexp = "^[a-z0-9]([-a-z0-9]*[a-z0-9])?$", message = "name must be a DNS-1123 label")
        String name,

        @NotBlank
        @Size(min = 1, max = 63)
        @Pattern(regexp = "^[a-z0-9]([-a-z0-9]*[a-z0-9])?$", message = "namespace must be a DNS-1123 label")
        String namespace,

        @NotNull
        @Min(2)
        @Max(3)
        Integer clickHouseReplicas,

        @NotBlank
        String clickHouseCpu,

        @NotBlank
        String clickHouseMemory,

        @NotBlank
        String clickHouseDiskSize,

        String storageClass,

        Boolean monitoringEnabled) {

    public CreateClusterRequest {
        if (monitoringEnabled == null) {
            monitoringEnabled = true;
        }
    }

    public boolean normalizedMonitoringEnabled() {
        return monitoringEnabled;
    }
}
