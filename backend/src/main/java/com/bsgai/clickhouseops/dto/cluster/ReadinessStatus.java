package com.bsgai.clickhouseops.dto.cluster;

public enum ReadinessStatus {
    READY,
    NOT_READY,
    CREATING,
    DELETING,
    FAILED,
    UNKNOWN
}
