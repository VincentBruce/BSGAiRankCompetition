package com.bsgai.clickhouseops.dto.cluster;

import java.util.List;

public record ClusterResourcesResponse(
        String clusterId,
        List<UnitSetResourceResponse> unitSets,
        List<UnitResourceResponse> units,
        List<PodResourceResponse> pods,
        List<ServiceResourceResponse> services,
        List<PvcResourceResponse> pvcs,
        int unattributedPvcCount) {
}
