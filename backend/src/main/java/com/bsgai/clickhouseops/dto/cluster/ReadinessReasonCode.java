package com.bsgai.clickhouseops.dto.cluster;

public enum ReadinessReasonCode {
    LIFECYCLE_CREATING,
    LIFECYCLE_DELETING,
    LIFECYCLE_FAILED,
    K8S_READ_FAILED,
    K8S_STATUS_UNREADABLE,
    ALL_EXPECTED_REPLICAS_READY,
    EXPECTED_REPLICAS_NOT_READY
}
