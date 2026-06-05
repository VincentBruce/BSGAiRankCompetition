package com.bsgai.clickhouseops.dto.cluster;

import java.time.LocalDateTime;

public record EventSnapshotResponse(
        String type,
        String reason,
        String message,
        String involvedObjectKind,
        String involvedObjectName,
        String firstSeenAt,
        String lastSeenAt,
        Integer count) {

    public EventSnapshotResponse(
            String type,
            String reason,
            String message,
            String involvedObjectKind,
            String involvedObjectName,
            LocalDateTime firstSeenAt,
            LocalDateTime lastSeenAt,
            Integer count) {
        this(
                type,
                reason,
                message,
                involvedObjectKind,
                involvedObjectName,
                ClusterReadTime.format(firstSeenAt),
                ClusterReadTime.format(lastSeenAt),
                count);
    }
}
