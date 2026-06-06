package com.bsgai.clickhouseops.service.cluster.create;

import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceComponent;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetApplyRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class UnitSetManifestBuilder {

    KubernetesUnitSetApplyRequest keeper(ClusterCreateCommand command, ClusterCreateNamePlan names) {
        return new KubernetesUnitSetApplyRequest(
                ClusterCreateConstants.API_VERSION_UNIT_OPERATOR,
                names.namespace(),
                names.keeperUnitSetName(),
                names.clusterId(),
                names.clusterName(),
                KubernetesResourceComponent.KEEPER,
                ClusterCreateLabels.unitSet(
                        names.clusterId(),
                        names.clusterName(),
                        KubernetesResourceComponent.KEEPER.sourceValue(),
                        ClusterCreateConstants.KEEPER_SERVICE_TYPE),
                keeperSpec(command, names),
                Map.of());
    }

    public KubernetesUnitSetApplyRequest clickHouse(ClusterCreateCommand command, ClusterCreateNamePlan names) {
        return new KubernetesUnitSetApplyRequest(
                ClusterCreateConstants.API_VERSION_UNIT_OPERATOR,
                names.namespace(),
                names.clickHouseUnitSetName(),
                names.clusterId(),
                names.clusterName(),
                KubernetesResourceComponent.CLICKHOUSE,
                ClusterCreateLabels.unitSet(
                        names.clusterId(),
                        names.clusterName(),
                        KubernetesResourceComponent.CLICKHOUSE.sourceValue(),
                        ClusterCreateConstants.CLICKHOUSE_SERVICE_TYPE),
                clickHouseSpec(command, names),
                Map.of("upm.api/clickhouse-keeper.service-name", names.keeperServiceNameForClickHouse()));
    }

    private Map<String, Object> keeperSpec(ClusterCreateCommand command, ClusterCreateNamePlan names) {
        Map<String, Object> spec = baseSpec(
                ClusterCreateConstants.KEEPER_SERVICE_TYPE,
                ClusterCreateConstants.KEEPER_REPLICAS,
                "250m",
                "512Mi",
                "1",
                "2Gi",
                "10Gi",
                "/var/lib/clickhouse-keeper",
                "/var/log/clickhouse-keeper",
                command.storageClass(),
                names.unitAgentAesSecretName());
        return Map.copyOf(spec);
    }

    private Map<String, Object> clickHouseSpec(ClusterCreateCommand command, ClusterCreateNamePlan names) {
        Map<String, Object> spec = baseSpec(
                ClusterCreateConstants.CLICKHOUSE_SERVICE_TYPE,
                command.clickHouseReplicas(),
                command.clickHouseCpu(),
                command.clickHouseMemory(),
                command.clickHouseCpu(),
                command.clickHouseMemory(),
                command.clickHouseDiskSize(),
                "/var/lib/clickhouse",
                "/var/log/clickhouse",
                command.storageClass(),
                names.unitAgentAesSecretName());
        if (command.monitoringEnabled()) {
            spec.put("podMonitor", Map.of("enable", true));
        }
        return Map.copyOf(spec);
    }

    private Map<String, Object> baseSpec(
            String type,
            int units,
            String requestCpu,
            String requestMemory,
            String limitCpu,
            String limitMemory,
            String diskSize,
            String dataMountPath,
            String logMountPath,
            String storageClass,
            String aesSecretName) {
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("type", type);
        spec.put("version", ClusterCreateConstants.CLICKHOUSE_VERSION);
        spec.put("units", units);
        spec.put("resources", Map.of(
                "requests", Map.of("cpu", requestCpu, "memory", requestMemory),
                "limits", Map.of("cpu", limitCpu, "memory", limitMemory)));
        spec.put("storage", List.of(storage("data", diskSize, dataMountPath, storageClass)));
        spec.put("emptyDir", List.of(Map.of(
                "name", "log",
                "size", "1Gi",
                "mountPath", logMountPath)));
        spec.put("unitService", Map.of("type", "ClusterIP"));
        spec.put("env", List.of(Map.of(
                "name", ClusterCreateConstants.AES_SECRET_KEY,
                "valueFrom", Map.of("secretKeyRef", Map.of(
                        "name", aesSecretName,
                        "key", ClusterCreateConstants.AES_SECRET_KEY)))));
        return spec;
    }

    private Map<String, Object> storage(String name, String size, String mountPath, String storageClass) {
        Map<String, Object> storage = new LinkedHashMap<>();
        storage.put("name", name);
        storage.put("size", size);
        storage.put("mountPath", mountPath);
        if (storageClass != null) {
            storage.put("storageClassName", storageClass);
        }
        return Map.copyOf(storage);
    }
}
