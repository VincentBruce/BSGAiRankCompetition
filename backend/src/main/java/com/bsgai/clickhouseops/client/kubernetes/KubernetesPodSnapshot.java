package com.bsgai.clickhouseops.client.kubernetes;

import com.bsgai.clickhouseops.dto.cluster.ReadinessReasonCode;

public record KubernetesPodSnapshot(
        String component,
        String name,
        String namespace,
        String phase,
        boolean ready,
        int restartCount,
        String nodeName,
        ReadinessReasonCode reasonCode) {
}
