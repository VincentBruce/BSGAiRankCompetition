package com.bsgai.clickhouseops.client.kubernetes;

import java.time.LocalDateTime;

public record KubernetesEventSnapshot(
        String type,
        String reason,
        String message,
        String involvedObjectKind,
        String involvedObjectName,
        LocalDateTime firstSeenAt,
        LocalDateTime lastSeenAt,
        Integer count) {
}
