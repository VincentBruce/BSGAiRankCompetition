package com.bsgai.clickhouseops.client.kubernetes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import io.fabric8.kubernetes.api.model.Event;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.PersistentVolumeClaim;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.Secret;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.client.KubernetesClientException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class KubernetesPreflightReadAdapterContractTest {

    private static final String API_VERSION = "upm.syntropycloud.io/v1alpha2";
    private static final String NAMESPACE = "analytics";

    private final FakeKubernetesResourceClient resourceClient = new FakeKubernetesResourceClient();
    private final Fabric8KubernetesAdapter adapter = new Fabric8KubernetesAdapter(resourceClient);

    @Test
    void namespaceExistsUsesOnlyReadOperationAndMapsFailures() {
        resourceClient.namespaces.add(NAMESPACE);

        assertThat(adapter.namespaceExists(NAMESPACE)).isTrue();
        assertThat(adapter.namespaceExists("missing")).isFalse();

        resourceClient.namespaceFailure = new KubernetesClientException("token raw-value password raw-value", 403, null);
        assertThatThrownBy(() -> adapter.namespaceExists(NAMESPACE))
                .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                    assertThat(exception.getType()).isEqualTo(ExternalErrorType.FORBIDDEN);
                    assertThat(exception.getCause()).isNull();
                    assertThat(exception.getMessage().toLowerCase()).doesNotContain("token", "password");
                });
    }

    @Test
    void findExistingResourcesReturnsExactMatchesAndSkipsMissingPodMonitorCrd() {
        resourceClient.existingKeys.add(key(API_VERSION, "UnitSet", "ch-prod-clickhouse"));
        resourceClient.existingKeys.add(key("v1", "Secret", "ch-prod-credentials"));
        resourceClient.existingKeys.add(key("v1", "Pod", "ch-prod-clickhouse-0"));
        resourceClient.existingKeys.add(key("v1", "PersistentVolumeClaim", "ch-prod-clickhouse-0-data"));
        resourceClient.existingKeys.add(key("v1", "Service", "ch-prod-clickhouse-0-svc"));
        resourceClient.existingKeys.add(key("v1", "ConfigMap", "ch-prod-clickhouse-config-template"));
        resourceClient.existingKeys.add(key("v1", "PodTemplate", "ch-prod-clickhouse-podtemplate"));
        resourceClient.existingKeys.add(key("monitoring.coreos.com/v1", "PodMonitor", "ch-prod-clickhouse-exporter-podmon"));
        resourceClient.podMonitorCrdExists = false;

        List<KubernetesExistingResource> withoutCrd = adapter.findExistingResources(NAMESPACE, preflightRefs());

        assertThat(withoutCrd)
                .extracting(resource -> resource.kind() + ":" + resource.name())
                .containsExactly(
                        "UnitSet:ch-prod-clickhouse",
                        "Secret:ch-prod-credentials",
                        "Pod:ch-prod-clickhouse-0",
                        "PersistentVolumeClaim:ch-prod-clickhouse-0-data",
                        "Service:ch-prod-clickhouse-0-svc",
                        "ConfigMap:ch-prod-clickhouse-config-template",
                        "PodTemplate:ch-prod-clickhouse-podtemplate");
        assertThat(resourceClient.resourceExistsCalls)
                .containsOnlyOnce("v1|ConfigMap|analytics|ch-prod-clickhouse-config-template");

        resourceClient.podMonitorCrdExists = true;
        List<KubernetesExistingResource> withCrd = adapter.findExistingResources(NAMESPACE, preflightRefs());

        assertThat(withCrd)
                .extracting(resource -> resource.kind() + ":" + resource.name())
                .contains("PodMonitor:ch-prod-clickhouse-exporter-podmon");
    }

    @Test
    void findExistingResourcesMapsReadFailures() {
        resourceClient.resourceFailure = new KubernetesClientException("kubeconfig raw-value", 500, null);

        assertThatThrownBy(() -> adapter.findExistingResources(NAMESPACE, preflightRefs()))
                .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                    assertThat(exception.getType()).isEqualTo(ExternalErrorType.UNKNOWN);
                    assertThat(exception.getCause()).isNull();
                    assertThat(exception.getMessage().toLowerCase()).doesNotContain("kubeconfig");
                });
    }

    private List<KubernetesResourceRef> preflightRefs() {
        return List.of(
                ref(API_VERSION, "UnitSet", "ch-prod-clickhouse", "clickhouse"),
                ref("v1", "Secret", "ch-prod-credentials", "cluster"),
                ref("v1", "Pod", "ch-prod-clickhouse-0", "clickhouse"),
                ref("v1", "PersistentVolumeClaim", "ch-prod-clickhouse-0-data", "clickhouse"),
                ref("v1", "Service", "ch-prod-clickhouse-0-svc", "clickhouse"),
                ref("v1", "ConfigMap", "ch-prod-clickhouse-config-template", "cluster"),
                ref("v1", "ConfigMap", "ch-prod-clickhouse-config-template", "clickhouse"),
                ref("v1", "PodTemplate", "ch-prod-clickhouse-podtemplate", "clickhouse"),
                ref("monitoring.coreos.com/v1", "PodMonitor", "ch-prod-clickhouse-exporter-podmon", "clickhouse"));
    }

    private KubernetesResourceRef ref(String apiVersion, String kind, String name, String component) {
        return new KubernetesResourceRef("cluster-0204-a", kind, apiVersion, name, NAMESPACE, component);
    }

    private String key(String apiVersion, String kind, String name) {
        return apiVersion + "|" + kind + "|" + NAMESPACE + "|" + name;
    }

    private static final class FakeKubernetesResourceClient implements KubernetesResourceClient {
        private final List<String> namespaces = new ArrayList<>();
        private final List<String> existingKeys = new ArrayList<>();
        private final List<String> resourceExistsCalls = new ArrayList<>();
        private RuntimeException namespaceFailure;
        private RuntimeException resourceFailure;
        private boolean podMonitorCrdExists;

        @Override
        public boolean namespaceExists(String namespace) {
            if (namespaceFailure != null) {
                throw namespaceFailure;
            }
            return namespaces.contains(namespace);
        }

        @Override
        public boolean resourceExists(KubernetesResourceRef ref) {
            if (resourceFailure != null) {
                throw resourceFailure;
            }
            resourceExistsCalls.add(ref.apiVersion() + "|" + ref.kind() + "|" + ref.namespace() + "|" + ref.name());
            if ("PodMonitor".equals(ref.kind()) && !podMonitorCrdExists) {
                return false;
            }
            return existingKeys.contains(ref.apiVersion() + "|" + ref.kind() + "|" + ref.namespace() + "|" + ref.name());
        }

        @Override
        public GenericKubernetesResource getGeneric(KubernetesResourceRef ref) {
            return null;
        }

        @Override
        public List<GenericKubernetesResource> listGeneric(
                String apiVersion,
                String kind,
                String namespace,
                Map<String, String> labels) {
            return List.of();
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
            return null;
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
            return null;
        }

        @Override
        public void deletePod(String namespace, String name) {
            throw new UnsupportedOperationException("read-only fake");
        }

        @Override
        public List<Pod> listPods(String namespace, Map<String, String> labels) {
            return List.of();
        }

        @Override
        public List<Service> listServices(String namespace, Map<String, String> labels) {
            return List.of();
        }

        @Override
        public List<PersistentVolumeClaim> listPersistentVolumeClaims(String namespace, Map<String, String> labels) {
            return List.of();
        }

        @Override
        public List<Event> listEvents(String namespace) {
            return List.of();
        }
    }
}
