package com.bsgai.clickhouseops.dto.cluster;

import java.util.List;

public record ClusterEventsResponse(
        String clusterId,
        List<EventSnapshotResponse> items,
        int limit) {
}
