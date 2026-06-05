package com.bsgai.clickhouseops.dto.cluster;

import java.util.List;

public record ClusterListResponse(
        List<ClusterListItemResponse> items,
        int page,
        int size,
        long total) {
}
