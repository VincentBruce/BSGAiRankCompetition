package com.bsgai.clickhouseops.service.cluster.create;

public enum ClusterCreatePreflightFailureReason {
    ACTIVE_CLUSTER_EXISTS,
    NAMESPACE_NOT_FOUND,
    RESIDUAL_RESOURCE_EXISTS,
    KUBERNETES_READ_FAILED
}
