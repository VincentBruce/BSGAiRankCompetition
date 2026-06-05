package com.bsgai.clickhouseops.dto.cluster;

import java.util.List;

public record ServiceResourceResponse(
        String component,
        String name,
        String namespace,
        String type,
        List<ServicePortResponse> ports,
        String clusterIp) {
}
