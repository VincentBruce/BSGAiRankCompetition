package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.client.kubernetes.KubernetesExistingResource;

public record ClusterCreatePreflightResult(
        ClusterCreatePreflightStatus status,
        ClusterCreatePreflightFailureReason failureReason,
        KubernetesExistingResource blocker,
        String message) {

    static ClusterCreatePreflightResult passed() {
        return new ClusterCreatePreflightResult(ClusterCreatePreflightStatus.PASSED, null, null, null);
    }

    static ClusterCreatePreflightResult failed(
            ClusterCreatePreflightFailureReason reason,
            KubernetesExistingResource blocker,
            String message) {
        return new ClusterCreatePreflightResult(ClusterCreatePreflightStatus.FAILED, reason, blocker, message);
    }
}
