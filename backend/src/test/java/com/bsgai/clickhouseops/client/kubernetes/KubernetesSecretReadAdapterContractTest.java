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
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class KubernetesSecretReadAdapterContractTest {

    private static final String CLUSTER_ID = "cluster-a";
    private static final String CLUSTER_NAME = "ch-a";
    private static final String NAMESPACE = "analytics";

    private final FakeKubernetesResourceClient resourceClient = new FakeKubernetesResourceClient();
    private final Fabric8KubernetesAdapter adapter = new Fabric8KubernetesAdapter(resourceClient);

    @Test
    void readSecretValueReturnsOnlyRequestedKeyWhenOwnershipMatches() {
        Secret secret = secret("ch-a-credentials", managedLabels());
        secret.setData(Map.of(
                "password", base64("runtime-password-value"),
                "other", base64("must-not-return")));
        secret.getMetadata().setResourceVersion("rv-1");
        resourceClient.secretByKey.put(secretKey(NAMESPACE, "ch-a-credentials"), secret);

        KubernetesSecretReadRequest request =
                new KubernetesSecretReadRequest(NAMESPACE, "ch-a-credentials", "password", CLUSTER_ID);

        KubernetesSecretValue value = adapter.readSecretValue(request).orElseThrow();

        assertThat(value.value()).isEqualTo("runtime-password-value");
        assertThat(value.resourceVersion()).isEqualTo("rv-1");
        assertThat(request.toString())
                .doesNotContain("runtime-password-value")
                .doesNotContain("must-not-return");
        assertThat(value.toString())
                .doesNotContain("runtime-password-value")
                .doesNotContain("must-not-return")
                .contains("value=<redacted>");
    }

    @Test
    void ownershipMismatchMissingSecretAndMissingKeyReturnEmptyWithoutSecretData() {
        Secret foreign = secret("foreign-credentials", Map.of(KubernetesLabels.MANAGED_BY, "someone-else"));
        foreign.setData(Map.of("password", base64("foreign-runtime-password")));
        resourceClient.secretByKey.put(secretKey(NAMESPACE, "foreign-credentials"), foreign);
        resourceClient.secretByKey.put(secretKey(NAMESPACE, "missing-key"), secret("missing-key", managedLabels()));

        assertThat(adapter.readSecretValue(new KubernetesSecretReadRequest(
                        NAMESPACE,
                        "foreign-credentials",
                        "password",
                        CLUSTER_ID)))
                .isEmpty();
        assertThat(adapter.readSecretValue(new KubernetesSecretReadRequest(
                        NAMESPACE,
                        "missing",
                        "password",
                        CLUSTER_ID)))
                .isEmpty();
        assertThat(adapter.readSecretValue(new KubernetesSecretReadRequest(
                        NAMESPACE,
                        "missing-key",
                        "password",
                        CLUSTER_ID)))
                .isEmpty();
    }

    @Test
    void readSecretValueMapsKubernetesFailuresWithoutRawCauseOrSecretLikeDetails() {
        resourceClient.secretGetFailure =
                new KubernetesClientException("forbidden while reading Secret data password=raw", 403, null);

        assertThatThrownBy(() -> adapter.readSecretValue(new KubernetesSecretReadRequest(
                        NAMESPACE,
                        "ch-a-credentials",
                        "password",
                        CLUSTER_ID)))
                .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                    assertThat(exception.getType()).isEqualTo(ExternalErrorType.FORBIDDEN);
                    assertThat(exception.getCause()).isNull();
                    assertThat(exception.getMessage().toLowerCase())
                            .doesNotContain("secret data")
                            .doesNotContain("password=raw");
                });
    }

    private Secret secret(String name, Map<String, String> labels) {
        Secret secret = new Secret();
        ObjectMeta metadata = new ObjectMeta();
        metadata.setName(name);
        metadata.setNamespace(NAMESPACE);
        metadata.setLabels(labels);
        secret.setMetadata(metadata);
        secret.setType("Opaque");
        return secret;
    }

    private Map<String, String> managedLabels() {
        return Map.of(
                KubernetesLabels.CLUSTER_ID, CLUSTER_ID,
                KubernetesLabels.CLUSTER_NAME, CLUSTER_NAME,
                KubernetesLabels.COMPONENT, KubernetesResourceComponent.CLUSTER.sourceValue(),
                KubernetesLabels.MANAGED_BY, KubernetesLabels.MANAGED_BY_VALUE);
    }

    private String base64(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private String secretKey(String namespace, String name) {
        return namespace + "|" + name;
    }

    private final class FakeKubernetesResourceClient implements KubernetesResourceClient {
        private final Map<String, Secret> secretByKey = new HashMap<>();
        private RuntimeException secretGetFailure;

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
            return resource;
        }

        @Override
        public void deleteGeneric(KubernetesResourceRef ref) {
        }

        @Override
        public Secret getSecret(String namespace, String name) {
            if (secretGetFailure != null) {
                throw secretGetFailure;
            }
            return secretByKey.get(secretKey(namespace, name));
        }

        @Override
        public Secret applySecret(Secret secret) {
            return secret;
        }

        @Override
        public void deleteSecret(String namespace, String name) {
        }

        @Override
        public Pod getPod(String namespace, String name) {
            return null;
        }

        @Override
        public void deletePod(String namespace, String name) {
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
