package com.bsgai.clickhouseops.client.kubernetes;

import java.util.List;

public record KubernetesServiceSnapshot(
        String component,
        String name,
        String namespace,
        String type,
        List<KubernetesServicePortSnapshot> ports,
        String clusterIp) {
}
