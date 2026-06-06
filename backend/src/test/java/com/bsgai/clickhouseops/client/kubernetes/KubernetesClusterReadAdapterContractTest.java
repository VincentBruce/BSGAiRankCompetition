package com.bsgai.clickhouseops.client.kubernetes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.dto.cluster.ReadinessReasonCode;
import com.bsgai.clickhouseops.dto.cluster.ResourceReadinessStatus;
import io.fabric8.kubernetes.api.model.ContainerStatus;
import io.fabric8.kubernetes.api.model.Event;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.ObjectReference;
import io.fabric8.kubernetes.api.model.OwnerReference;
import io.fabric8.kubernetes.api.model.PersistentVolumeClaim;
import io.fabric8.kubernetes.api.model.PersistentVolumeClaimSpec;
import io.fabric8.kubernetes.api.model.PersistentVolumeClaimStatus;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.PodSpec;
import io.fabric8.kubernetes.api.model.PodStatus;
import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.Secret;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.ServicePort;
import io.fabric8.kubernetes.api.model.ServiceSpec;
import io.fabric8.kubernetes.client.KubernetesClientException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class KubernetesClusterReadAdapterContractTest {

    private static final String API_VERSION = "upm.syntropycloud.io/v1alpha2";
    private static final KubernetesClusterRef CLUSTER = new KubernetesClusterRef("cluster-a", "ch-a", "analytics");

    private final FakeKubernetesResourceClient resourceClient = new FakeKubernetesResourceClient();
    private final Fabric8KubernetesAdapter adapter = new Fabric8KubernetesAdapter(resourceClient);

    @Test
    void resourcesUseTopLevelUnitSetExactAddressAndDiscoverDerivedResourcesByLabelFirst() {
        KubernetesResourceRef clickhouseRef = unitSetRef("ch-a-clickhouse", "clickhouse");
        resourceClient.genericByKey.put(key(clickhouseRef), generic(
                "UnitSet",
                "ch-a-clickhouse",
                labels("clickhouse"),
                Map.of("units", 2),
                Map.of("readyUnits", 2, "phase", "Running"),
                List.of()));
        resourceClient.genericLists.put(
                "Unit|" + CLUSTER.namespace(),
                List.of(generic(
                        "Unit",
                        "ch-a-clickhouse-0",
                        labels("clickhouse"),
                        Map.of("volumeClaimTemplates", List.of(Map.of("metadata", Map.of("name", "data")))),
                        Map.of("podName", "ch-a-clickhouse-0", "phase", "Running", "ready", true),
                        ownerRefs("UnitSet", "ch-a-clickhouse"))));
        resourceClient.pods.add(pod("ch-a-clickhouse-0", labels("clickhouse"), ownerRefs("Unit", "ch-a-clickhouse-0"), true, 1));
        resourceClient.services.add(service("ch-a-clickhouse", labels("clickhouse"), ownerRefs("UnitSet", "ch-a-clickhouse")));
        resourceClient.pvcs.add(pvc("data-ch-a-clickhouse-0", labels("clickhouse"), "Bound"));

        KubernetesClusterResourcesSnapshot snapshot = adapter.readResources(CLUSTER, List.of(clickhouseRef));

        assertThat(snapshot.unitSets()).singleElement().satisfies(unitSet -> {
            assertThat(unitSet.component()).isEqualTo("CLICKHOUSE");
            assertThat(unitSet.desiredReplicas()).isEqualTo(2);
            assertThat(unitSet.readyReplicas()).isEqualTo(2);
            assertThat(unitSet.readinessStatus()).isEqualTo(ResourceReadinessStatus.READY);
        });
        assertThat(snapshot.units()).singleElement().satisfies(unit -> {
            assertThat(unit.component()).isEqualTo("CLICKHOUSE");
            assertThat(unit.podName()).isEqualTo("ch-a-clickhouse-0");
            assertThat(unit.readinessStatus()).isEqualTo(ResourceReadinessStatus.READY);
        });
        assertThat(snapshot.pods()).singleElement().satisfies(pod -> {
            assertThat(pod.component()).isEqualTo("CLICKHOUSE");
            assertThat(pod.ready()).isTrue();
            assertThat(pod.restartCount()).isEqualTo(1);
        });
        assertThat(snapshot.services()).singleElement().satisfies(service -> {
            assertThat(service.component()).isEqualTo("CLICKHOUSE");
            assertThat(service.ports()).singleElement().satisfies(port -> assertThat(port.port()).isEqualTo(8123));
        });
        assertThat(snapshot.pvcs()).singleElement().satisfies(pvc -> assertThat(pvc.component()).isEqualTo("CLICKHOUSE"));
        assertThat(snapshot.unattributedPvcCount()).isZero();
    }

    @Test
    void podSnapshotsExposeInternalUidDeletionAndOwnershipWithoutChangingReadModelFields() {
        KubernetesResourceRef clickhouseRef = unitSetRef("ch-a-clickhouse", "clickhouse");
        resourceClient.genericByKey.put(key(clickhouseRef), generic(
                "UnitSet",
                "ch-a-clickhouse",
                labels("clickhouse"),
                Map.of("units", 2),
                Map.of("readyUnits", 2),
                List.of()));
        resourceClient.genericLists.put(
                "Unit|" + CLUSTER.namespace(),
                List.of(generic(
                        "Unit",
                        "ch-a-clickhouse-0",
                        labels("clickhouse"),
                        Map.of(),
                        Map.of("podName", "ch-a-clickhouse-0", "ready", true),
                        ownerRefs("UnitSet", "ch-a-clickhouse"))));
        Pod pod = pod("ch-a-clickhouse-0", labels("clickhouse"), ownerRefs("Unit", "ch-a-clickhouse-0"), true, 0);
        pod.getMetadata().setUid("pod-uid-a");
        pod.getMetadata().setDeletionTimestamp("2026-06-06T09:59:00Z");
        resourceClient.pods.add(pod);

        KubernetesClusterResourcesSnapshot snapshot = adapter.readResources(CLUSTER, List.of(clickhouseRef));

        assertThat(snapshot.pods()).singleElement().satisfies(actual -> {
            assertThat(actual.uid()).isEqualTo("pod-uid-a");
            assertThat(actual.deleting()).isTrue();
            assertThat(actual.ownedByControlPlane()).isTrue();
            assertThat(actual.component()).isEqualTo("CLICKHOUSE");
            assertThat(actual.name()).isEqualTo("ch-a-clickhouse-0");
            assertThat(actual.namespace()).isEqualTo(CLUSTER.namespace());
            assertThat(actual.phase()).isEqualTo("Running");
            assertThat(actual.ready()).isTrue();
        });
    }

    @Test
    void derivedResourcesFallBackToOwnerReferencesAndUnattributedPvcCountWhenLabelsAreMissing() {
        KubernetesResourceRef keeperRef = unitSetRef("ch-a-keeper", "keeper");
        resourceClient.genericByKey.put(key(keeperRef), generic(
                "UnitSet",
                "ch-a-keeper",
                labels("keeper"),
                Map.of("units", 3),
                Map.of("readyUnits", 2, "phase", "Reconciling"),
                List.of()));
        resourceClient.genericLists.put(
                "Unit|" + CLUSTER.namespace(),
                List.of(generic(
                        "Unit",
                        "ch-a-keeper-0",
                        Map.of(),
                        Map.of("volumeClaimTemplates", List.of(Map.of("metadata", Map.of("name", "data")))),
                        Map.of("podName", "ch-a-keeper-0", "phase", "Pending", "ready", false),
                        ownerRefs("UnitSet", "ch-a-keeper"))));
        resourceClient.pods.add(pod("ch-a-keeper-0", Map.of(), ownerRefs("Unit", "ch-a-keeper-0"), false, 0));
        resourceClient.services.add(service("ch-a-keeper", Map.of(), ownerRefs("UnitSet", "ch-a-keeper")));
        resourceClient.pvcs.add(pvc("ch-a-keeper-0-data", Map.of(), "Pending"));
        resourceClient.pvcs.add(pvc("orphan-pvc", Map.of(), "Bound"));

        KubernetesClusterResourcesSnapshot snapshot = adapter.readResources(CLUSTER, List.of(keeperRef));

        assertThat(snapshot.units()).singleElement().satisfies(unit -> assertThat(unit.component()).isEqualTo("KEEPER"));
        assertThat(snapshot.pods()).singleElement().satisfies(pod -> assertThat(pod.component()).isEqualTo("KEEPER"));
        assertThat(snapshot.services()).singleElement().satisfies(service -> assertThat(service.component()).isEqualTo("KEEPER"));
        assertThat(snapshot.pvcs()).singleElement().satisfies(pvc -> assertThat(pvc.name()).isEqualTo("ch-a-keeper-0-data"));
        assertThat(snapshot.unattributedPvcCount()).isEqualTo(1);
    }

    @Test
    void resourcesIncludePodTemplatesForDeleteResidualDiscovery() {
        KubernetesResourceRef clickhouseRef = unitSetRef("ch-a-clickhouse", "clickhouse");
        resourceClient.genericByKey.put(key(clickhouseRef), generic(
                "UnitSet",
                "ch-a-clickhouse",
                labels("clickhouse"),
                Map.of("units", 2),
                Map.of("readyUnits", 2),
                List.of()));
        resourceClient.genericLists.put(
                "PodTemplate|" + CLUSTER.namespace(),
                List.of(generic(
                        "PodTemplate",
                        "ch-a-clickhouse-podtemplate",
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        ownerRefs("UnitSet", "ch-a-clickhouse"))));

        KubernetesClusterResourcesSnapshot snapshot = adapter.readResources(CLUSTER, List.of(clickhouseRef));

        assertThat(snapshot.podTemplates()).singleElement().satisfies(podTemplate -> {
            assertThat(podTemplate.component()).isEqualTo("CLICKHOUSE");
            assertThat(podTemplate.name()).isEqualTo("ch-a-clickhouse-podtemplate");
            assertThat(podTemplate.namespace()).isEqualTo(CLUSTER.namespace());
        });
    }

    @Test
    void unreadableGenericStatusDoesNotTreatMissingReadyCountAsZero() {
        KubernetesResourceRef clickhouseRef = unitSetRef("ch-a-clickhouse", "clickhouse");
        resourceClient.genericByKey.put(key(clickhouseRef), generic(
                "UnitSet",
                "ch-a-clickhouse",
                labels("clickhouse"),
                Map.of("units", 2),
                Map.of("phase", "Running"),
                List.of()));

        Map<String, KubernetesReadinessSnapshot> readiness =
                adapter.readReadiness(List.of(CLUSTER), Map.of(CLUSTER.id(), List.of(clickhouseRef)));
        List<KubernetesUnitSetSnapshot> unitSets = adapter.readUnitSets(List.of(clickhouseRef));

        assertThat(readiness.get(CLUSTER.id()).statusReadable()).isFalse();
        assertThat(readiness.get(CLUSTER.id()).clickHouseReady()).isNull();
        assertThat(unitSets).singleElement().satisfies(unitSet -> {
            assertThat(unitSet.readyReplicas()).isNull();
            assertThat(unitSet.readinessStatus()).isEqualTo(ResourceReadinessStatus.UNKNOWN);
            assertThat(unitSet.reasonCode()).isEqualTo(ReadinessReasonCode.K8S_STATUS_UNREADABLE);
        });
    }

    @Test
    void unreadableGenericStatusDoesNotFailWhenReadyCountIsNonNumeric() {
        KubernetesResourceRef clickhouseRef = unitSetRef("ch-a-clickhouse", "clickhouse");
        resourceClient.genericByKey.put(key(clickhouseRef), generic(
                "UnitSet",
                "ch-a-clickhouse",
                labels("clickhouse"),
                Map.of("units", 2),
                Map.of("readyUnits", "unknown", "phase", "Running"),
                List.of()));

        Map<String, KubernetesReadinessSnapshot> readiness =
                adapter.readReadiness(List.of(CLUSTER), Map.of(CLUSTER.id(), List.of(clickhouseRef)));
        List<KubernetesUnitSetSnapshot> unitSets = adapter.readUnitSets(List.of(clickhouseRef));

        assertThat(readiness.get(CLUSTER.id()).statusReadable()).isFalse();
        assertThat(unitSets).singleElement().satisfies(unitSet -> {
            assertThat(unitSet.readyReplicas()).isNull();
            assertThat(unitSet.readinessStatus()).isEqualTo(ResourceReadinessStatus.UNKNOWN);
            assertThat(unitSet.reasonCode()).isEqualTo(ReadinessReasonCode.K8S_STATUS_UNREADABLE);
        });
    }

    @Test
    void eventsOnlyReturnRelatedObjectsAndSortByDerivedLastSeenAtDescending() {
        resourceClient.events.add(event(
                "early",
                "Normal",
                "Pulled",
                "Pod",
                "ch-a-clickhouse-0",
                "2026-06-01T10:00:00Z",
                "2026-06-01T10:01:00Z",
                1));
        resourceClient.events.add(event(
                "late",
                "Warning",
                "FailedScheduling",
                "Pod",
                "ch-a-clickhouse-0",
                "2026-06-01T10:00:00Z",
                "2026-06-01T10:05:00Z",
                3));
        resourceClient.events.add(event(
                "unrelated",
                "Warning",
                "FailedScheduling",
                "Pod",
                "unrelated",
                "2026-06-01T10:00:00Z",
                "2026-06-01T10:06:00Z",
                1));
        Event noTimestamp = event(
                "no-timestamp",
                "Normal",
                "NoTimestamp",
                "Pod",
                "ch-a-clickhouse-0",
                null,
                null,
                null);
        noTimestamp.getMetadata().setCreationTimestamp(null);
        resourceClient.events.add(noTimestamp);
        KubernetesResourceRef ref = unitSetRef("ch-a-clickhouse", "clickhouse");
        resourceClient.genericByKey.put(key(ref), generic(
                "UnitSet",
                "ch-a-clickhouse",
                labels("clickhouse"),
                Map.of("units", 2),
                Map.of("readyUnits", 2),
                List.of()));
        resourceClient.genericLists.put(
                "Unit|" + CLUSTER.namespace(),
                List.of(generic(
                        "Unit",
                        "ch-a-clickhouse-0",
                        labels("clickhouse"),
                        Map.of(),
                        Map.of("podName", "ch-a-clickhouse-0"),
                        ownerRefs("UnitSet", "ch-a-clickhouse"))));
        resourceClient.pods.add(pod("ch-a-clickhouse-0", labels("clickhouse"), ownerRefs("Unit", "ch-a-clickhouse-0"), true, 0));

        List<KubernetesEventSnapshot> events = adapter.readEvents(CLUSTER, List.of(ref), 10);

        assertThat(events).extracting(KubernetesEventSnapshot::reason)
                .containsExactly("FailedScheduling", "Pulled", "NoTimestamp");
        assertThat(events.getFirst().lastSeenAt()).isEqualTo(LocalDateTime.of(2026, 6, 1, 10, 5));
        assertThat(events.getLast().lastSeenAt()).isNull();
    }

    @Test
    void kubernetesExceptionsAreMappedAndSanitized() {
        resourceClient.failure = new KubernetesClientException("token raw-value password raw-value", 403, null);

        assertThatThrownBy(() -> adapter.readResources(CLUSTER, List.of()))
                .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                    assertThat(exception.getType()).isEqualTo(ExternalErrorType.FORBIDDEN);
                    assertThat(exception.getCause()).isNull();
                    assertThat(exception.getMessage().toLowerCase())
                            .doesNotContain("token")
                            .doesNotContain("password");
                });
    }

    private KubernetesResourceRef unitSetRef(String name, String component) {
        return new KubernetesResourceRef(CLUSTER.id(), "UnitSet", API_VERSION, name, CLUSTER.namespace(), component);
    }

    private GenericKubernetesResource generic(
            String kind,
            String name,
            Map<String, String> labels,
            Map<String, Object> spec,
            Map<String, Object> status,
            List<OwnerReference> ownerReferences) {
        GenericKubernetesResource resource = new GenericKubernetesResource();
        resource.setApiVersion(API_VERSION);
        resource.setKind(kind);
        resource.setMetadata(metadata(name, labels, ownerReferences));
        resource.setAdditionalProperty("spec", spec);
        resource.setAdditionalProperty("status", status);
        return resource;
    }

    private Pod pod(String name, Map<String, String> labels, List<OwnerReference> ownerReferences, boolean ready, int restartCount) {
        Pod pod = new Pod();
        pod.setMetadata(metadata(name, labels, ownerReferences));
        PodStatus status = new PodStatus();
        status.setPhase(ready ? "Running" : "Pending");
        ContainerStatus containerStatus = new ContainerStatus();
        containerStatus.setReady(ready);
        containerStatus.setRestartCount(restartCount);
        status.setContainerStatuses(List.of(containerStatus));
        pod.setStatus(status);
        PodSpec spec = new PodSpec();
        spec.setNodeName("node-a");
        pod.setSpec(spec);
        return pod;
    }

    private Service service(String name, Map<String, String> labels, List<OwnerReference> ownerReferences) {
        Service service = new Service();
        service.setMetadata(metadata(name, labels, ownerReferences));
        ServiceSpec spec = new ServiceSpec();
        spec.setType("ClusterIP");
        spec.setClusterIP("10.0.0.1");
        ServicePort port = new ServicePort();
        port.setName("http");
        port.setPort(8123);
        port.setProtocol("TCP");
        spec.setPorts(List.of(port));
        service.setSpec(spec);
        return service;
    }

    private PersistentVolumeClaim pvc(String name, Map<String, String> labels, String phase) {
        PersistentVolumeClaim pvc = new PersistentVolumeClaim();
        pvc.setMetadata(metadata(name, labels, List.of()));
        PersistentVolumeClaimSpec spec = new PersistentVolumeClaimSpec();
        spec.setStorageClassName("standard");
        spec.setVolumeName("pv-" + name);
        pvc.setSpec(spec);
        PersistentVolumeClaimStatus status = new PersistentVolumeClaimStatus();
        status.setPhase(phase);
        status.setCapacity(Map.of("storage", new Quantity("100Gi")));
        pvc.setStatus(status);
        return pvc;
    }

    private Event event(
            String name,
            String type,
            String reason,
            String involvedKind,
            String involvedName,
            String firstTimestamp,
            String lastTimestamp,
            Integer count) {
        Event event = new Event();
        event.setMetadata(metadata(name, Map.of(), List.of()));
        event.setType(type);
        event.setReason(reason);
        event.setMessage("message for " + reason);
        ObjectReference involvedObject = new ObjectReference();
        involvedObject.setKind(involvedKind);
        involvedObject.setName(involvedName);
        event.setInvolvedObject(involvedObject);
        event.setFirstTimestamp(firstTimestamp);
        event.setLastTimestamp(lastTimestamp);
        event.setCount(count);
        return event;
    }

    private ObjectMeta metadata(String name, Map<String, String> labels, List<OwnerReference> ownerReferences) {
        ObjectMeta metadata = new ObjectMeta();
        metadata.setName(name);
        metadata.setNamespace(CLUSTER.namespace());
        metadata.setLabels(labels);
        metadata.setOwnerReferences(ownerReferences);
        metadata.setCreationTimestamp("2026-06-01T09:00:00Z");
        return metadata;
    }

    private List<OwnerReference> ownerRefs(String kind, String name) {
        OwnerReference ownerReference = new OwnerReference();
        ownerReference.setKind(kind);
        ownerReference.setName(name);
        return List.of(ownerReference);
    }

    private Map<String, String> labels(String component) {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put(KubernetesLabels.MANAGED_BY, KubernetesLabels.MANAGED_BY_VALUE);
        labels.put(KubernetesLabels.CLUSTER_ID, CLUSTER.id());
        labels.put(KubernetesLabels.CLUSTER_NAME, CLUSTER.name());
        labels.put(KubernetesLabels.COMPONENT, component);
        return labels;
    }

    private String key(KubernetesResourceRef ref) {
        return ref.apiVersion() + "|" + ref.kind() + "|" + ref.namespace() + "|" + ref.name();
    }

    private static final class FakeKubernetesResourceClient implements KubernetesResourceClient {
        private final Map<String, GenericKubernetesResource> genericByKey = new HashMap<>();
        private final Map<String, List<GenericKubernetesResource>> genericLists = new HashMap<>();
        private final List<Pod> pods = new ArrayList<>();
        private final List<Service> services = new ArrayList<>();
        private final List<PersistentVolumeClaim> pvcs = new ArrayList<>();
        private final List<Event> events = new ArrayList<>();
        private RuntimeException failure;

        @Override
        public GenericKubernetesResource getGeneric(KubernetesResourceRef ref) {
            throwIfFailure();
            return genericByKey.get(ref.apiVersion() + "|" + ref.kind() + "|" + ref.namespace() + "|" + ref.name());
        }

        @Override
        public List<GenericKubernetesResource> listGeneric(String apiVersion, String kind, String namespace, Map<String, String> labels) {
            throwIfFailure();
            return filterByLabels(genericLists.getOrDefault(kind + "|" + namespace, List.of()), labels);
        }

        @Override
        public GenericKubernetesResource applyGeneric(GenericKubernetesResource resource) {
            throw new UnsupportedOperationException("read-only fake");
        }

        @Override
        public void deleteGeneric(KubernetesResourceRef ref) {
            throw new UnsupportedOperationException("read-only fake");
        }

        @Override
        public Secret getSecret(String namespace, String name) {
            throw new UnsupportedOperationException("read-only fake");
        }

        @Override
        public Secret applySecret(Secret secret) {
            throw new UnsupportedOperationException("read-only fake");
        }

        @Override
        public void deleteSecret(String namespace, String name) {
            throw new UnsupportedOperationException("read-only fake");
        }

        @Override
        public Pod getPod(String namespace, String name) {
            throw new UnsupportedOperationException("read-only fake");
        }

        @Override
        public void deletePod(String namespace, String name) {
            throw new UnsupportedOperationException("read-only fake");
        }

        @Override
        public List<Pod> listPods(String namespace, Map<String, String> labels) {
            throwIfFailure();
            return filterByLabels(pods, labels);
        }

        @Override
        public List<Service> listServices(String namespace, Map<String, String> labels) {
            throwIfFailure();
            return filterByLabels(services, labels);
        }

        @Override
        public List<PersistentVolumeClaim> listPersistentVolumeClaims(String namespace, Map<String, String> labels) {
            throwIfFailure();
            return filterByLabels(pvcs, labels);
        }

        @Override
        public List<Event> listEvents(String namespace) {
            throwIfFailure();
            return events;
        }

        private <T extends io.fabric8.kubernetes.api.model.HasMetadata> List<T> filterByLabels(List<T> resources, Map<String, String> labels) {
            return resources.stream()
                    .filter(resource -> labels.entrySet().stream()
                            .allMatch(entry -> entry.getValue().equals(resource.getMetadata().getLabels().get(entry.getKey()))))
                    .toList();
        }

        private void throwIfFailure() {
            if (failure != null) {
                throw failure;
            }
        }
    }
}
