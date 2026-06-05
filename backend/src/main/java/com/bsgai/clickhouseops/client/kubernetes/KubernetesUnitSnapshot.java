package com.bsgai.clickhouseops.client.kubernetes;

import com.bsgai.clickhouseops.dto.cluster.ReadinessReasonCode;
import com.bsgai.clickhouseops.dto.cluster.ResourceReadinessStatus;

public record KubernetesUnitSnapshot(
        String component,
        String name,
        String namespace,
        String podName,
        ResourceReadinessStatus readinessStatus,
        String observedStatus,
        ReadinessReasonCode reasonCode) {
}
