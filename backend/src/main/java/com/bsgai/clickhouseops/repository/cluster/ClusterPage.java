package com.bsgai.clickhouseops.repository.cluster;

import com.bsgai.clickhouseops.model.cluster.Cluster;
import java.util.List;

public record ClusterPage(
        List<Cluster> items,
        long total) {
}
