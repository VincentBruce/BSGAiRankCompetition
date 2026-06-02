package com.bsgai.clickhouseops.model.cluster;

public enum ClusterLifecyclePhase {
    CREATING,
    RUNNING,
    DELETING,
    CREATE_FAILED,
    DELETE_FAILED,
    DELETED
}
