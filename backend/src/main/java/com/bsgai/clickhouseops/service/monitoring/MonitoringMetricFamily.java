package com.bsgai.clickhouseops.service.monitoring;

public enum MonitoringMetricFamily {
    POD_CPU("cores", false),
    POD_MEMORY("bytes", false),
    QUERY_QPS("qps", true),
    ACTIVE_PARTS("count", true),
    REPLICA_STATUS("count", true),
    MUTATION_MERGE("count", true);

    private final String unit;
    private final boolean fallbackCapable;

    MonitoringMetricFamily(String unit, boolean fallbackCapable) {
        this.unit = unit;
        this.fallbackCapable = fallbackCapable;
    }

    public String unit() {
        return unit;
    }

    public boolean fallbackCapable() {
        return fallbackCapable;
    }
}
