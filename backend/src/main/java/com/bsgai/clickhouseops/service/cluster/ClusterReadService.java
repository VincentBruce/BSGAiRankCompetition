package com.bsgai.clickhouseops.service.cluster;

import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterResourcesSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesEventSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPodSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPvcSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesServicePortSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesServiceSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSnapshot;
import com.bsgai.clickhouseops.dto.cluster.ClusterDetailResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterEventsResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterListItemResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterListResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterMonitoringResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterReadTime;
import com.bsgai.clickhouseops.dto.cluster.ClusterReadinessResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterResourcesResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterSpecResponse;
import com.bsgai.clickhouseops.dto.cluster.EventSnapshotResponse;
import com.bsgai.clickhouseops.dto.cluster.LastOperationResponse;
import com.bsgai.clickhouseops.dto.cluster.PodResourceResponse;
import com.bsgai.clickhouseops.dto.cluster.PvcResourceResponse;
import com.bsgai.clickhouseops.dto.cluster.ReadinessReasonCode;
import com.bsgai.clickhouseops.dto.cluster.ReadinessStatus;
import com.bsgai.clickhouseops.dto.cluster.ServicePortResponse;
import com.bsgai.clickhouseops.dto.cluster.ServiceResourceResponse;
import com.bsgai.clickhouseops.dto.cluster.UnitResourceResponse;
import com.bsgai.clickhouseops.dto.cluster.UnitSetResourceResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.resource.ClusterResource;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.repository.cluster.ClusterPage;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.resource.ClusterResourceRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;

@Service
public class ClusterReadService {

    private final ClusterRepository clusterRepository;
    private final ClusterResourceRepository clusterResourceRepository;
    private final OperationTaskRepository operationTaskRepository;
    private final KubernetesAdapter kubernetesAdapter;

    public ClusterReadService(
            ClusterRepository clusterRepository,
            ClusterResourceRepository clusterResourceRepository,
            OperationTaskRepository operationTaskRepository,
            KubernetesAdapter kubernetesAdapter) {
        this.clusterRepository = clusterRepository;
        this.clusterResourceRepository = clusterResourceRepository;
        this.operationTaskRepository = operationTaskRepository;
        this.kubernetesAdapter = kubernetesAdapter;
    }

    public ClusterListResponse listClusters(String keyword, ClusterLifecyclePhase phase, int page, int size) {
        ClusterPage clusterPage = clusterRepository.findActivePage(keyword, phase, page, size);
        List<Cluster> clusters = clusterPage.items();
        List<String> clusterIds = clusters.stream().map(Cluster::id).toList();
        Map<String, List<ClusterResource>> resourcesByClusterId = clusterResourceRepository.findByClusterIds(clusterIds);
        Map<String, OperationTask> latestTasks = operationTaskRepository.findLatestByClusterIds(clusterIds);
        Map<String, KubernetesReadinessSnapshot> readinessSnapshots = new LinkedHashMap<>();
        boolean kubernetesReadFailed = false;
        try {
            readinessSnapshots = kubernetesAdapter.readReadiness(
                    clusters.stream().map(this::toClusterRef).toList(),
                    toResourceRefsByClusterId(resourcesByClusterId));
        } catch (ExternalSystemException exception) {
            kubernetesReadFailed = true;
        }

        boolean finalKubernetesReadFailed = kubernetesReadFailed;
        Map<String, KubernetesReadinessSnapshot> finalReadinessSnapshots = readinessSnapshots;
        List<ClusterListItemResponse> items = clusters.stream()
                .map(cluster -> toListItem(
                        cluster,
                        finalReadinessSnapshots.get(cluster.id()),
                        finalKubernetesReadFailed,
                        latestTasks.get(cluster.id())))
                .toList();
        return new ClusterListResponse(items, page, size, clusterPage.total());
    }

    public ClusterDetailResponse getCluster(String clusterId) {
        Cluster cluster = activeCluster(clusterId);
        List<ClusterResource> resources = clusterResourceRepository.findByClusterId(clusterId);
        List<KubernetesResourceRef> unitSetRefs = toResourceRefs(resources).stream()
                .filter(ref -> "UnitSet".equals(ref.kind()))
                .toList();
        List<KubernetesUnitSetSnapshot> unitSets = List.of();
        boolean kubernetesReadFailed = false;
        try {
            unitSets = kubernetesAdapter.readUnitSets(unitSetRefs);
        } catch (ExternalSystemException exception) {
            kubernetesReadFailed = true;
        }
        ClusterReadinessResponse readiness = deriveReadiness(
                cluster,
                readinessFromUnitSets(unitSets),
                kubernetesReadFailed);
        return new ClusterDetailResponse(
                cluster.id(),
                cluster.name(),
                cluster.namespace(),
                cluster.chVersion(),
                new ClusterSpecResponse(
                        cluster.chReplicas(),
                        cluster.keeperReplicas(),
                        cluster.chCpu(),
                        cluster.chMemory(),
                        cluster.chDiskSize(),
                        cluster.storageClass(),
                        cluster.monitoringEnabled()),
                cluster.lifecyclePhase().name(),
                readiness,
                monitoring(cluster),
                unitSets.stream().map(this::toUnitSetResponse).toList(),
                operationTaskRepository.findLatestByClusterId(cluster.id()).map(this::toLastOperation).orElse(null),
                ClusterReadTime.format(cluster.createdAt()),
                ClusterReadTime.format(cluster.updatedAt()));
    }

    public ClusterResourcesResponse getResources(String clusterId) {
        Cluster cluster = activeCluster(clusterId);
        try {
            KubernetesClusterResourcesSnapshot snapshot = kubernetesAdapter.readResources(
                    toClusterRef(cluster),
                    toResourceRefs(clusterResourceRepository.findByClusterId(clusterId)));
            return new ClusterResourcesResponse(
                    clusterId,
                    snapshot.unitSets().stream().map(this::toUnitSetResponse).toList(),
                    snapshot.units().stream().map(this::toUnitResponse).toList(),
                    snapshot.pods().stream().map(this::toPodResponse).toList(),
                    snapshot.services().stream().map(this::toServiceResponse).toList(),
                    snapshot.pvcs().stream().map(this::toPvcResponse).toList(),
                    snapshot.unattributedPvcCount());
        } catch (ExternalSystemException exception) {
            throw new BusinessException(ApiErrorCode.KUBERNETES_RESOURCE_READ_FAILED);
        }
    }

    public ClusterEventsResponse getEvents(String clusterId, int limit) {
        Cluster cluster = activeCluster(clusterId);
        try {
            List<KubernetesEventSnapshot> events = kubernetesAdapter.readEvents(
                    toClusterRef(cluster),
                    toResourceRefs(clusterResourceRepository.findByClusterId(clusterId)),
                    limit);
            return new ClusterEventsResponse(
                    clusterId,
                    events.stream().map(this::toEventResponse).toList(),
                    limit);
        } catch (ExternalSystemException exception) {
            throw new BusinessException(ApiErrorCode.KUBERNETES_RESOURCE_READ_FAILED);
        }
    }

    private Cluster activeCluster(String clusterId) {
        return clusterRepository.findActiveById(clusterId)
                .orElseThrow(() -> new BusinessException(ApiErrorCode.CLUSTER_NOT_FOUND));
    }

    private ClusterListItemResponse toListItem(
            Cluster cluster,
            KubernetesReadinessSnapshot readinessSnapshot,
            boolean kubernetesReadFailed,
            OperationTask lastOperation) {
        return new ClusterListItemResponse(
                cluster.id(),
                cluster.name(),
                cluster.namespace(),
                cluster.chReplicas(),
                cluster.keeperReplicas(),
                cluster.lifecyclePhase().name(),
                deriveReadiness(cluster, readinessSnapshot, kubernetesReadFailed),
                monitoring(cluster),
                lastOperation == null ? null : toLastOperation(lastOperation),
                ClusterReadTime.format(cluster.createdAt()));
    }

    private ClusterReadinessResponse deriveReadiness(
            Cluster cluster,
            KubernetesReadinessSnapshot snapshot,
            boolean kubernetesReadFailed) {
        Map<String, Object> evidence = readinessEvidence(cluster, snapshot);
        if (cluster.lifecyclePhase() == ClusterLifecyclePhase.CREATING) {
            return new ClusterReadinessResponse(ReadinessStatus.CREATING, ReadinessReasonCode.LIFECYCLE_CREATING, evidence);
        }
        if (cluster.lifecyclePhase() == ClusterLifecyclePhase.DELETING) {
            return new ClusterReadinessResponse(ReadinessStatus.DELETING, ReadinessReasonCode.LIFECYCLE_DELETING, evidence);
        }
        if (cluster.lifecyclePhase() == ClusterLifecyclePhase.CREATE_FAILED
                || cluster.lifecyclePhase() == ClusterLifecyclePhase.DELETE_FAILED) {
            return new ClusterReadinessResponse(ReadinessStatus.FAILED, ReadinessReasonCode.LIFECYCLE_FAILED, evidence);
        }
        if (kubernetesReadFailed) {
            return new ClusterReadinessResponse(ReadinessStatus.UNKNOWN, ReadinessReasonCode.K8S_READ_FAILED, evidence);
        }
        if (snapshot == null || !snapshot.statusReadable()) {
            return new ClusterReadinessResponse(ReadinessStatus.UNKNOWN, ReadinessReasonCode.K8S_STATUS_UNREADABLE, evidence);
        }
        boolean ready = Objects.equals(snapshot.clickHouseReady(), cluster.chReplicas())
                && Objects.equals(snapshot.keeperReady(), cluster.keeperReplicas());
        return new ClusterReadinessResponse(
                ready ? ReadinessStatus.READY : ReadinessStatus.NOT_READY,
                ready ? ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY : ReadinessReasonCode.EXPECTED_REPLICAS_NOT_READY,
                evidence);
    }

    private Map<String, Object> readinessEvidence(Cluster cluster, KubernetesReadinessSnapshot snapshot) {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("clickHouseExpected", cluster.chReplicas());
        evidence.put("clickHouseReady", snapshot == null ? null : snapshot.clickHouseReady());
        evidence.put("keeperExpected", cluster.keeperReplicas());
        evidence.put("keeperReady", snapshot == null ? null : snapshot.keeperReady());
        return evidence;
    }

    private KubernetesReadinessSnapshot readinessFromUnitSets(List<KubernetesUnitSetSnapshot> unitSets) {
        Integer clickHouseReady = readyReplicas(unitSets, "CLICKHOUSE");
        Integer keeperReady = readyReplicas(unitSets, "KEEPER");
        return new KubernetesReadinessSnapshot(clickHouseReady != null && keeperReady != null, clickHouseReady, keeperReady);
    }

    private Integer readyReplicas(List<KubernetesUnitSetSnapshot> unitSets, String component) {
        return unitSets.stream()
                .filter(unitSet -> component.equals(unitSet.component()))
                .map(KubernetesUnitSetSnapshot::readyReplicas)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private ClusterMonitoringResponse monitoring(Cluster cluster) {
        return new ClusterMonitoringResponse(
                cluster.monitoringEnabled(),
                cluster.monitoringEnabled() ? "NOT_CHECKED" : "DISABLED");
    }

    private LastOperationResponse toLastOperation(OperationTask task) {
        return new LastOperationResponse(
                task.id(),
                task.type().name(),
                task.status().name(),
                ClusterReadTime.format(task.createdAt()));
    }

    private KubernetesClusterRef toClusterRef(Cluster cluster) {
        return new KubernetesClusterRef(cluster.id(), cluster.name(), cluster.namespace());
    }

    private Map<String, List<KubernetesResourceRef>> toResourceRefsByClusterId(
            Map<String, List<ClusterResource>> resourcesByClusterId) {
        Map<String, List<KubernetesResourceRef>> result = new LinkedHashMap<>();
        resourcesByClusterId.forEach((clusterId, resources) -> result.put(clusterId, toResourceRefs(resources)));
        return result;
    }

    private List<KubernetesResourceRef> toResourceRefs(List<ClusterResource> resources) {
        return resources.stream()
                .map(resource -> new KubernetesResourceRef(
                        resource.clusterId(),
                        resource.kind(),
                        resource.apiVersion(),
                        resource.name(),
                        resource.namespace(),
                        resource.component() == null ? null : resource.component().databaseValue()))
                .toList();
    }

    private UnitSetResourceResponse toUnitSetResponse(KubernetesUnitSetSnapshot snapshot) {
        return new UnitSetResourceResponse(
                snapshot.component(),
                snapshot.name(),
                snapshot.namespace(),
                snapshot.desiredReplicas(),
                snapshot.readyReplicas(),
                snapshot.readinessStatus(),
                snapshot.observedStatus(),
                snapshot.reasonCode());
    }

    private UnitResourceResponse toUnitResponse(KubernetesUnitSnapshot snapshot) {
        return new UnitResourceResponse(
                snapshot.component(),
                snapshot.name(),
                snapshot.namespace(),
                snapshot.podName(),
                snapshot.readinessStatus(),
                snapshot.observedStatus(),
                snapshot.reasonCode());
    }

    private PodResourceResponse toPodResponse(KubernetesPodSnapshot snapshot) {
        return new PodResourceResponse(
                snapshot.component(),
                snapshot.name(),
                snapshot.namespace(),
                snapshot.phase(),
                snapshot.ready(),
                snapshot.restartCount(),
                snapshot.nodeName(),
                snapshot.reasonCode());
    }

    private ServiceResourceResponse toServiceResponse(KubernetesServiceSnapshot snapshot) {
        return new ServiceResourceResponse(
                snapshot.component(),
                snapshot.name(),
                snapshot.namespace(),
                snapshot.type(),
                snapshot.ports().stream().map(this::toServicePortResponse).toList(),
                snapshot.clusterIp());
    }

    private ServicePortResponse toServicePortResponse(KubernetesServicePortSnapshot snapshot) {
        return new ServicePortResponse(snapshot.name(), snapshot.port(), snapshot.protocol());
    }

    private PvcResourceResponse toPvcResponse(KubernetesPvcSnapshot snapshot) {
        return new PvcResourceResponse(
                snapshot.component(),
                snapshot.name(),
                snapshot.namespace(),
                snapshot.phase(),
                snapshot.capacity(),
                snapshot.storageClass(),
                snapshot.volumeName());
    }

    private EventSnapshotResponse toEventResponse(KubernetesEventSnapshot snapshot) {
        return new EventSnapshotResponse(
                snapshot.type(),
                snapshot.reason(),
                snapshot.message(),
                snapshot.involvedObjectKind(),
                snapshot.involvedObjectName(),
                snapshot.firstSeenAt(),
                snapshot.lastSeenAt(),
                snapshot.count());
    }
}
