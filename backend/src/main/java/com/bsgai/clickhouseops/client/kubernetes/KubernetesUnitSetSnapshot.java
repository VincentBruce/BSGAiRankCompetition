package com.bsgai.clickhouseops.client.kubernetes;

import com.bsgai.clickhouseops.dto.cluster.ReadinessReasonCode;
import com.bsgai.clickhouseops.dto.cluster.ResourceReadinessStatus;

public record KubernetesUnitSetSnapshot(
        String component,
        String name,
        String namespace,
        Integer desiredReplicas,
        Integer readyReplicas,
        ResourceReadinessStatus readinessStatus,
        String observedStatus,
        ReadinessReasonCode reasonCode) {
}
