package com.bsgai.clickhouseops.client.kubernetes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.Event;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.PersistentVolumeClaim;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.Secret;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.client.KubernetesClientException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class KubernetesWriteAdapterContractTest {

    private static final String API_VERSION = "upm.syntropycloud.io/v1alpha2";
    private static final String CLUSTER_ID = "cluster-a";
    private static final String CLUSTER_NAME = "ch-a";
    private static final String NAMESPACE = "analytics";

    private final FakeKubernetesResourceClient resourceClient = new FakeKubernetesResourceClient();
    private final Fabric8KubernetesAdapter adapter = new Fabric8KubernetesAdapter(resourceClient);

    @Test
    void applyUnitSetWritesMetadataSpecAnnotationsAndManagedLabelsWhenTargetIsMissing() {
        Map<String, Object> spec = Map.of(
                "replicas", 2,
                "template", Map.of("metadata", Map.of("name", "unit-template")));
        KubernetesUnitSetApplyRequest request = new KubernetesUnitSetApplyRequest(
                API_VERSION,
                NAMESPACE,
                "ch-a-clickhouse",
                CLUSTER_ID,
                CLUSTER_NAME,
                KubernetesResourceComponent.CLICKHOUSE,
                spec,
                Map.of("ops.example/trace", "create-1"));

        KubernetesOperationResult result = adapter.applyUnitSet(request);

        assertThat(result).isEqualTo(new KubernetesOperationResult(
                KubernetesOperationStatus.APPLIED,
                "UnitSet",
                NAMESPACE,
                "ch-a-clickhouse"));
        GenericKubernetesResource applied = resourceClient.genericByKey.get(genericKey(API_VERSION, "UnitSet", NAMESPACE, "ch-a-clickhouse"));
        assertThat(applied.getApiVersion()).isEqualTo(API_VERSION);
        assertThat(applied.getKind()).isEqualTo("UnitSet");
        assertThat(applied.getAdditionalProperties().get("spec")).isEqualTo(spec);
        assertThat(applied.getMetadata().getAnnotations()).containsEntry("ops.example/trace", "create-1");
        assertThat(applied.getMetadata().getLabels()).containsAllEntriesOf(managedLabels("clickhouse"));
    }

    @Test
    void applyUnitSetAllowsOwnedTargetAndRefusesForeignTargetWithoutWriting() {
        KubernetesUnitSetApplyRequest request = unitSetApplyRequest("ch-a-clickhouse", KubernetesResourceComponent.CLICKHOUSE);
        resourceClient.genericByKey.put(
                genericKey(API_VERSION, "UnitSet", NAMESPACE, "ch-a-clickhouse"),
                generic("UnitSet", "ch-a-clickhouse", managedLabels("clickhouse"), Map.of("replicas", 1)));

        assertThat(adapter.applyUnitSet(request).status()).isEqualTo(KubernetesOperationStatus.APPLIED);
        assertThat(resourceClient.genericApplyCount).isEqualTo(1);

        resourceClient.genericApplyCount = 0;
        resourceClient.genericByKey.put(
                genericKey(API_VERSION, "UnitSet", NAMESPACE, "ch-a-clickhouse"),
                generic("UnitSet", "ch-a-clickhouse", Map.of(KubernetesLabels.MANAGED_BY, "someone-else"), Map.of("replicas", 1)));

        KubernetesOperationResult mismatch = adapter.applyUnitSet(request);

        assertThat(mismatch.status()).isEqualTo(KubernetesOperationStatus.OWNERSHIP_MISMATCH);
        assertThat(resourceClient.genericApplyCount).isZero();
        assertThat(resourceClient.genericByKey
                        .get(genericKey(API_VERSION, "UnitSet", NAMESPACE, "ch-a-clickhouse"))
                        .getAdditionalProperties()
                        .get("spec"))
                .isEqualTo(Map.of("replicas", 1));
    }

    @Test
    void deleteUnitSetChecksOwnershipAndTreatsMissingTargetsAsIdempotentNotFound() {
        KubernetesUnitSetDeleteRequest request =
                new KubernetesUnitSetDeleteRequest(API_VERSION, NAMESPACE, "ch-a-clickhouse", CLUSTER_ID);

        assertThat(adapter.deleteUnitSet(request).status()).isEqualTo(KubernetesOperationStatus.NOT_FOUND);
        assertThat(resourceClient.genericDeleteCount).isZero();

        resourceClient.genericByKey.put(
                genericKey(API_VERSION, "UnitSet", NAMESPACE, "ch-a-clickhouse"),
                generic("UnitSet", "ch-a-clickhouse", Map.of(KubernetesLabels.MANAGED_BY, "someone-else"), Map.of()));
        assertThat(adapter.deleteUnitSet(request).status()).isEqualTo(KubernetesOperationStatus.OWNERSHIP_MISMATCH);
        assertThat(resourceClient.genericByKey).containsKey(genericKey(API_VERSION, "UnitSet", NAMESPACE, "ch-a-clickhouse"));
        assertThat(resourceClient.genericDeleteCount).isZero();

        resourceClient.genericByKey.put(
                genericKey(API_VERSION, "UnitSet", NAMESPACE, "ch-a-clickhouse"),
                generic("UnitSet", "ch-a-clickhouse", managedLabels("clickhouse"), Map.of()));
        assertThat(adapter.deleteUnitSet(request).status()).isEqualTo(KubernetesOperationStatus.DELETED);
        assertThat(resourceClient.genericByKey).doesNotContainKey(genericKey(API_VERSION, "UnitSet", NAMESPACE, "ch-a-clickhouse"));
        assertThat(resourceClient.genericDeleteCount).isEqualTo(1);
    }

    @Test
    void deleteUnitSetMapsKubernetesNotFoundReadToNotFoundResult() {
        resourceClient.genericGetFailure = new KubernetesClientException("not found", 404, null);
        KubernetesUnitSetDeleteRequest request =
                new KubernetesUnitSetDeleteRequest(API_VERSION, NAMESPACE, "ch-a-clickhouse", CLUSTER_ID);

        KubernetesOperationResult result = adapter.deleteUnitSet(request);

        assertThat(result.status()).isEqualTo(KubernetesOperationStatus.NOT_FOUND);
        assertThat(resourceClient.genericDeleteCount).isZero();
    }

    @Test
    void deleteOperationsMapDeleteRaceNotFoundToNotFoundResult() {
        resourceClient.genericByKey.put(
                genericKey(API_VERSION, "UnitSet", NAMESPACE, "ch-a-clickhouse"),
                generic("UnitSet", "ch-a-clickhouse", managedLabels("clickhouse"), Map.of()));
        resourceClient.secretByKey.put(secretKey(NAMESPACE, "ch-a-credentials"), secret("ch-a-credentials", managedLabels("cluster")));
        resourceClient.configMapByKey.put(
                configMapKey(NAMESPACE, "ch-a-clickhouse-config-template"),
                configMap(NAMESPACE, "ch-a-clickhouse-config-template", managedLabels("cluster"), Map.of(), Map.of()));
        resourceClient.podByKey.put(podKey(NAMESPACE, "ch-a-clickhouse-0"), pod("ch-a-clickhouse-0", managedLabels("clickhouse")));
        resourceClient.genericDeleteFailure = new KubernetesClientException("not found", 404, null);
        resourceClient.secretDeleteFailure = new KubernetesClientException("not found", 404, null);
        resourceClient.configMapDeleteFailure = new KubernetesClientException("not found", 404, null);
        resourceClient.podDeleteFailure = new KubernetesClientException("not found", 404, null);

        assertThat(adapter.deleteUnitSet(new KubernetesUnitSetDeleteRequest(API_VERSION, NAMESPACE, "ch-a-clickhouse", CLUSTER_ID))
                        .status())
                .isEqualTo(KubernetesOperationStatus.NOT_FOUND);
        assertThat(adapter.deleteSecret(new KubernetesSecretDeleteRequest(NAMESPACE, "ch-a-credentials", CLUSTER_ID)).status())
                .isEqualTo(KubernetesOperationStatus.NOT_FOUND);
        assertThat(adapter.deleteConfigMap(new KubernetesConfigMapDeleteRequest(NAMESPACE, "ch-a-clickhouse-config-template", CLUSTER_ID)).status())
                .isEqualTo(KubernetesOperationStatus.NOT_FOUND);
        assertThat(adapter.deletePod(new KubernetesPodDeleteRequest(NAMESPACE, "ch-a-clickhouse-0", CLUSTER_ID)).status())
                .isEqualTo(KubernetesOperationStatus.NOT_FOUND);
    }

    @Test
    void applySecretWritesManagedLabelsAndNeverExposesSecretDataInResultOrToString() {
        KubernetesSecretApplyRequest request = secretApplyRequest(Map.of("password", "plain-secret-value"), Map.of());

        KubernetesOperationResult result = adapter.applySecret(request);

        assertThat(result).isEqualTo(new KubernetesOperationResult(
                KubernetesOperationStatus.APPLIED,
                "Secret",
                NAMESPACE,
                "ch-a-credentials"));
        assertThat(result.toString()).doesNotContain("plain-secret-value");
        assertThat(request.toString()).doesNotContain("plain-secret-value");
        Secret applied = resourceClient.secretByKey.get(secretKey(NAMESPACE, "ch-a-credentials"));
        assertThat(applied.getType()).isEqualTo("Opaque");
        assertThat(applied.getMetadata().getLabels()).containsAllEntriesOf(managedLabels("cluster"));
        assertThat(applied.getStringData()).containsEntry("password", "plain-secret-value");
    }

    @Test
    void applySecretAllowsOwnedTargetAndRefusesForeignTargetWithoutWritingSecretValue() {
        KubernetesSecretApplyRequest request = secretApplyRequest(Map.of("password", "new-secret-value"), Map.of());
        resourceClient.secretByKey.put(secretKey(NAMESPACE, "ch-a-credentials"), secret("ch-a-credentials", managedLabels("cluster")));

        assertThat(adapter.applySecret(request).status()).isEqualTo(KubernetesOperationStatus.APPLIED);
        assertThat(resourceClient.secretApplyCount).isEqualTo(1);
        assertThat(resourceClient.secretByKey.get(secretKey(NAMESPACE, "ch-a-credentials")).getStringData())
                .containsEntry("password", "new-secret-value");

        resourceClient.secretApplyCount = 0;
        resourceClient.secretByKey.put(
                secretKey(NAMESPACE, "ch-a-credentials"),
                secret("ch-a-credentials", Map.of(KubernetesLabels.CLUSTER_ID, "other-cluster")));

        KubernetesOperationResult mismatch = adapter.applySecret(request);

        assertThat(mismatch.status()).isEqualTo(KubernetesOperationStatus.OWNERSHIP_MISMATCH);
        assertThat(resourceClient.secretApplyCount).isZero();
        assertThat(resourceClient.secretByKey.get(secretKey(NAMESPACE, "ch-a-credentials")).getStringData())
                .doesNotContainEntry("password", "new-secret-value");
    }

    @Test
    void applySecretMapsExternalFailuresWithoutKeepingRawCauseOrSecretValue() {
        KubernetesSecretApplyRequest request = secretApplyRequest(Map.of("password", "plain-secret-value"), Map.of());
        resourceClient.secretApplyFailure =
                new KubernetesClientException("forbidden secret payload password=plain-secret-value", 403, null);

        assertThatThrownBy(() -> adapter.applySecret(request))
                .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                    assertThat(exception.getType()).isEqualTo(ExternalErrorType.FORBIDDEN);
                    assertThat(exception.getCause()).isNull();
                    assertThat(exception.getMessage())
                            .doesNotContain("plain-secret-value")
                            .doesNotContain("password=");
                });
    }

    @Test
    void readConfigMapReturnsSourceDataAndMapsReadFailuresWithoutRawCause() {
        resourceClient.configMapByKey.put(
                configMapKey("upm-system", "clickhouse-26.3.9.8-config-template"),
                configMap("upm-system", "clickhouse-26.3.9.8-config-template", Map.of(), Map.of("config.xml", "template-body"), Map.of()));

        assertThat(adapter.readConfigMap("upm-system", "clickhouse-26.3.9.8-config-template"))
                .hasValueSatisfying(configMap -> assertThat(configMap.data()).containsEntry("config.xml", "template-body"));
        assertThat(adapter.readConfigMap("upm-system", "missing")).isEmpty();

        resourceClient.configMapGetFailure = new KubernetesClientException("token raw password raw", 403, null);
        assertThatThrownBy(() -> adapter.readConfigMap("upm-system", "clickhouse-26.3.9.8-config-template"))
                .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                    assertThat(exception.getType()).isEqualTo(ExternalErrorType.FORBIDDEN);
                    assertThat(exception.getCause()).isNull();
                    assertThat(exception.getMessage().toLowerCase())
                            .doesNotContain("token")
                            .doesNotContain("password");
                });
    }

    @Test
    void applyConfigMapUsesManagedOwnershipAndVersionAnnotationWithoutExposingData() {
        KubernetesConfigMapApplyRequest request = new KubernetesConfigMapApplyRequest(
                NAMESPACE,
                "ch-a-clickhouse-config-template",
                CLUSTER_ID,
                CLUSTER_NAME,
                KubernetesResourceComponent.CLUSTER,
                Map.of("users.xml", "rendered-password-hash"),
                managedLabels("cluster"),
                Map.of("kubectl.kubernetes.io/default-container-version", "26.3.9.8"));

        KubernetesOperationResult result = adapter.applyConfigMap(request);

        assertThat(result.status()).isEqualTo(KubernetesOperationStatus.APPLIED);
        assertThat(result.toString()).doesNotContain("rendered-password-hash");
        assertThat(request.toString()).doesNotContain("rendered-password-hash");
        ConfigMap applied = resourceClient.configMapByKey.get(configMapKey(NAMESPACE, "ch-a-clickhouse-config-template"));
        assertThat(applied.getData()).containsEntry("users.xml", "rendered-password-hash");
        assertThat(applied.getMetadata().getLabels()).containsAllEntriesOf(managedLabels("cluster"));
        assertThat(applied.getMetadata().getAnnotations())
                .containsEntry("kubectl.kubernetes.io/default-container-version", "26.3.9.8");

        resourceClient.configMapApplyCount = 0;
        resourceClient.configMapByKey.put(
                configMapKey(NAMESPACE, "ch-a-clickhouse-config-template"),
                configMap(NAMESPACE, "ch-a-clickhouse-config-template", Map.of(KubernetesLabels.MANAGED_BY, "someone-else"), Map.of(), Map.of()));

        KubernetesOperationResult mismatch = adapter.applyConfigMap(request);

        assertThat(mismatch.status()).isEqualTo(KubernetesOperationStatus.OWNERSHIP_MISMATCH);
        assertThat(resourceClient.configMapApplyCount).isZero();
    }

    @Test
    void applyConfigMapMapsExternalFailuresWithoutKeepingRawCauseOrRenderedData() {
        KubernetesConfigMapApplyRequest request = new KubernetesConfigMapApplyRequest(
                NAMESPACE,
                "ch-a-clickhouse-config-template",
                CLUSTER_ID,
                CLUSTER_NAME,
                KubernetesResourceComponent.CLUSTER,
                Map.of("users.xml", "rendered-password-hash"),
                managedLabels("cluster"),
                Map.of("kubectl.kubernetes.io/default-container-version", "26.3.9.8"));
        resourceClient.configMapApplyFailure =
                new KubernetesClientException("forbidden rendered-password-hash password", 403, null);

        assertThatThrownBy(() -> adapter.applyConfigMap(request))
                .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                    assertThat(exception.getType()).isEqualTo(ExternalErrorType.FORBIDDEN);
                    assertThat(exception.getCause()).isNull();
                    assertThat(exception.getMessage())
                            .doesNotContain("rendered-password-hash")
                            .doesNotContain("password");
                });
    }

    @Test
    void deleteConfigMapChecksOwnershipAndTreatsMissingTargetsAsIdempotentNotFound() {
        KubernetesConfigMapDeleteRequest request =
                new KubernetesConfigMapDeleteRequest(NAMESPACE, "ch-a-clickhouse-config-template", CLUSTER_ID);

        assertThat(adapter.deleteConfigMap(request).status()).isEqualTo(KubernetesOperationStatus.NOT_FOUND);
        assertThat(resourceClient.configMapDeleteCount).isZero();

        resourceClient.configMapByKey.put(
                configMapKey(NAMESPACE, "ch-a-clickhouse-config-template"),
                configMap(
                        NAMESPACE,
                        "ch-a-clickhouse-config-template",
                        Map.of(KubernetesLabels.MANAGED_BY, "someone-else"),
                        Map.of("users.xml", "foreign-rendered-password-hash"),
                        Map.of()));
        assertThat(adapter.deleteConfigMap(request).status()).isEqualTo(KubernetesOperationStatus.OWNERSHIP_MISMATCH);
        assertThat(resourceClient.configMapByKey).containsKey(configMapKey(NAMESPACE, "ch-a-clickhouse-config-template"));
        assertThat(resourceClient.configMapDeleteCount).isZero();

        resourceClient.configMapByKey.put(
                configMapKey(NAMESPACE, "ch-a-clickhouse-config-template"),
                configMap(
                        NAMESPACE,
                        "ch-a-clickhouse-config-template",
                        managedLabels("cluster"),
                        Map.of("users.xml", "rendered-password-hash"),
                        Map.of()));
        KubernetesOperationResult result = adapter.deleteConfigMap(request);

        assertThat(result.status()).isEqualTo(KubernetesOperationStatus.DELETED);
        assertThat(result.toString()).doesNotContain("rendered-password-hash");
        assertThat(request.toString()).doesNotContain("rendered-password-hash");
        assertThat(resourceClient.configMapByKey).doesNotContainKey(configMapKey(NAMESPACE, "ch-a-clickhouse-config-template"));
        assertThat(resourceClient.configMapDeleteCount).isEqualTo(1);
    }

    @Test
    void deleteConfigMapMapsExternalFailuresWithoutKeepingRawCauseOrConfigData() {
        KubernetesConfigMapDeleteRequest request =
                new KubernetesConfigMapDeleteRequest(NAMESPACE, "ch-a-clickhouse-config-template", CLUSTER_ID);
        resourceClient.configMapByKey.put(
                configMapKey(NAMESPACE, "ch-a-clickhouse-config-template"),
                configMap(
                        NAMESPACE,
                        "ch-a-clickhouse-config-template",
                        managedLabels("cluster"),
                        Map.of("users.xml", "rendered-password-hash"),
                        Map.of()));
        resourceClient.configMapDeleteFailure =
                new KubernetesClientException("forbidden rendered-password-hash password token", 403, null);

        assertThatThrownBy(() -> adapter.deleteConfigMap(request))
                .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                    assertThat(exception.getType()).isEqualTo(ExternalErrorType.FORBIDDEN);
                    assertThat(exception.getCause()).isNull();
                    assertThat(exception.getMessage())
                            .doesNotContain("rendered-password-hash")
                            .doesNotContain("password")
                            .doesNotContain("token");
                });
    }

    @Test
    void deleteSecretChecksOwnershipAndTreatsMissingTargetsAsIdempotentNotFound() {
        KubernetesSecretDeleteRequest request = new KubernetesSecretDeleteRequest(NAMESPACE, "ch-a-credentials", CLUSTER_ID);

        assertThat(adapter.deleteSecret(request).status()).isEqualTo(KubernetesOperationStatus.NOT_FOUND);

        resourceClient.secretByKey.put(
                secretKey(NAMESPACE, "ch-a-credentials"),
                secret("ch-a-credentials", Map.of(KubernetesLabels.MANAGED_BY, "someone-else")));
        assertThat(adapter.deleteSecret(request).status()).isEqualTo(KubernetesOperationStatus.OWNERSHIP_MISMATCH);
        assertThat(resourceClient.secretByKey).containsKey(secretKey(NAMESPACE, "ch-a-credentials"));
        assertThat(resourceClient.secretDeleteCount).isZero();

        resourceClient.secretByKey.put(secretKey(NAMESPACE, "ch-a-credentials"), secret("ch-a-credentials", managedLabels("cluster")));
        assertThat(adapter.deleteSecret(request).status()).isEqualTo(KubernetesOperationStatus.DELETED);
        assertThat(resourceClient.secretByKey).doesNotContainKey(secretKey(NAMESPACE, "ch-a-credentials"));
        assertThat(resourceClient.secretDeleteCount).isEqualTo(1);
    }

    @Test
    void deletePodUsesManagedLabelsOnlyAndNeverFallsBackToOwnerReference() {
        KubernetesPodDeleteRequest request = new KubernetesPodDeleteRequest(NAMESPACE, "ch-a-clickhouse-0", CLUSTER_ID);

        assertThat(adapter.deletePod(request).status()).isEqualTo(KubernetesOperationStatus.NOT_FOUND);

        resourceClient.podByKey.put(podKey(NAMESPACE, "ch-a-clickhouse-0"), pod("ch-a-clickhouse-0", Map.of()));
        assertThat(adapter.deletePod(request).status()).isEqualTo(KubernetesOperationStatus.OWNERSHIP_MISMATCH);
        assertThat(resourceClient.podDeleteCount).isZero();

        resourceClient.podByKey.put(podKey(NAMESPACE, "ch-a-clickhouse-0"), pod("ch-a-clickhouse-0", managedLabels("clickhouse")));
        assertThat(adapter.deletePod(request).status()).isEqualTo(KubernetesOperationStatus.DELETED);
        assertThat(resourceClient.podByKey).doesNotContainKey(podKey(NAMESPACE, "ch-a-clickhouse-0"));
        assertThat(resourceClient.podDeleteCount).isEqualTo(1);
    }

    @Test
    void boundaryKeepsFabric8OutOfServiceTaskAndControllerPackages() throws IOException {
        List<String> violations;
        try (var files = Files.walk(Path.of("src/main/java/com/bsgai/clickhouseops"))) {
            violations = files
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(this::isServiceTaskOrController)
                    .filter(path -> contains(path, "io.fabric8.kubernetes"))
                    .map(Path::toString)
                    .toList();
        }

        assertThat(violations).isEmpty();
    }

    @Test
    void boundaryDoesNotIntroduceUnsafeWriteEndpointsMigrationsOrDependencyChanges() throws IOException {
        assertThat(sourceMatches("src/main/java/com/bsgai/clickhouseops/controller", "@(Put|Patch)Mapping"))
                .isEmpty();
        try (var migrations = Files.list(Path.of("src/main/resources/db/migration"))) {
            assertThat(migrations.filter(path -> path.getFileName().toString().endsWith(".sql"))
                            .map(Path::toString)
                            .sorted()
                            .toList())
                    .containsExactly(
                            "src/main/resources/db/migration/V1__persistence_foundation.sql",
                            "src/main/resources/db/migration/V2__credential_backend.sql",
                            "src/main/resources/db/migration/V3__diagnosis_backend.sql");
        }
        assertThat(Files.readString(Path.of("../pom.xml"))).contains("<fabric8.kubernetes-client.version>7.7.0</fabric8.kubernetes-client.version>");
        assertThat(Files.readString(Path.of("pom.xml"))).doesNotContain("kubernetes-server-mock");
    }

    private KubernetesUnitSetApplyRequest unitSetApplyRequest(String name, KubernetesResourceComponent component) {
        return new KubernetesUnitSetApplyRequest(
                API_VERSION,
                NAMESPACE,
                name,
                CLUSTER_ID,
                CLUSTER_NAME,
                component,
                Map.of("replicas", 2),
                Map.of());
    }

    private KubernetesSecretApplyRequest secretApplyRequest(Map<String, String> stringData, Map<String, String> data) {
        return new KubernetesSecretApplyRequest(
                NAMESPACE,
                "ch-a-credentials",
                CLUSTER_ID,
                CLUSTER_NAME,
                KubernetesResourceComponent.CLUSTER,
                stringData,
                data,
                Map.of());
    }

    private GenericKubernetesResource generic(String kind, String name, Map<String, String> labels, Map<String, Object> spec) {
        GenericKubernetesResource resource = new GenericKubernetesResource();
        resource.setApiVersion(API_VERSION);
        resource.setKind(kind);
        resource.setMetadata(metadata(name, labels));
        resource.setAdditionalProperty("spec", spec);
        return resource;
    }

    private Secret secret(String name, Map<String, String> labels) {
        Secret secret = new Secret();
        secret.setMetadata(metadata(name, labels));
        secret.setType("Opaque");
        return secret;
    }

    private ConfigMap configMap(
            String namespace,
            String name,
            Map<String, String> labels,
            Map<String, String> data,
            Map<String, String> annotations) {
        ConfigMap configMap = new ConfigMap();
        ObjectMeta metadata = metadata(name, labels);
        metadata.setNamespace(namespace);
        metadata.setAnnotations(annotations);
        configMap.setMetadata(metadata);
        configMap.setData(data);
        return configMap;
    }

    private Pod pod(String name, Map<String, String> labels) {
        Pod pod = new Pod();
        pod.setMetadata(metadata(name, labels));
        return pod;
    }

    private ObjectMeta metadata(String name, Map<String, String> labels) {
        ObjectMeta metadata = new ObjectMeta();
        metadata.setName(name);
        metadata.setNamespace(NAMESPACE);
        metadata.setLabels(labels);
        return metadata;
    }

    private Map<String, String> managedLabels(String component) {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put(KubernetesLabels.CLUSTER_ID, CLUSTER_ID);
        labels.put(KubernetesLabels.CLUSTER_NAME, CLUSTER_NAME);
        labels.put(KubernetesLabels.COMPONENT, component);
        labels.put(KubernetesLabels.MANAGED_BY, KubernetesLabels.MANAGED_BY_VALUE);
        return labels;
    }

    private String genericKey(String apiVersion, String kind, String namespace, String name) {
        return apiVersion + "|" + kind + "|" + namespace + "|" + name;
    }

    private String secretKey(String namespace, String name) {
        return namespace + "|" + name;
    }

    private String configMapKey(String namespace, String name) {
        return namespace + "|" + name;
    }

    private String podKey(String namespace, String name) {
        return namespace + "|" + name;
    }

    private boolean isServiceTaskOrController(Path path) {
        String normalized = path.toString();
        return normalized.contains("/service/") || normalized.contains("/task/") || normalized.contains("/controller/");
    }

    private List<String> sourceMatches(String root, String regex) throws IOException {
        try (var files = Files.walk(Path.of(root))) {
            return files
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> read(path).matches("(?s).*" + regex + ".*"))
                    .map(Path::toString)
                    .toList();
        }
    }

    private boolean contains(Path path, String text) {
        return read(path).contains(text);
    }

    private String read(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to inspect source file", exception);
        }
    }

    private final class FakeKubernetesResourceClient implements KubernetesResourceClient {
        private final Map<String, GenericKubernetesResource> genericByKey = new HashMap<>();
        private final Map<String, Secret> secretByKey = new HashMap<>();
        private final Map<String, ConfigMap> configMapByKey = new HashMap<>();
        private final Map<String, Pod> podByKey = new HashMap<>();
        private RuntimeException genericGetFailure;
        private RuntimeException configMapGetFailure;
        private RuntimeException configMapApplyFailure;
        private RuntimeException configMapDeleteFailure;
        private RuntimeException secretApplyFailure;
        private RuntimeException genericDeleteFailure;
        private RuntimeException secretDeleteFailure;
        private RuntimeException podDeleteFailure;
        private int genericApplyCount;
        private int genericDeleteCount;
        private int secretApplyCount;
        private int configMapApplyCount;
        private int configMapDeleteCount;
        private int secretDeleteCount;
        private int podDeleteCount;

        @Override
        public GenericKubernetesResource getGeneric(KubernetesResourceRef ref) {
            if (genericGetFailure != null) {
                throw genericGetFailure;
            }
            return genericByKey.get(genericKey(ref.apiVersion(), ref.kind(), ref.namespace(), ref.name()));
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
            genericApplyCount++;
            genericByKey.put(genericKey(
                    resource.getApiVersion(),
                    resource.getKind(),
                    resource.getMetadata().getNamespace(),
                    resource.getMetadata().getName()), resource);
            return resource;
        }

        @Override
        public void deleteGeneric(KubernetesResourceRef ref) {
            if (genericDeleteFailure != null) {
                throw genericDeleteFailure;
            }
            genericDeleteCount++;
            genericByKey.remove(genericKey(ref.apiVersion(), ref.kind(), ref.namespace(), ref.name()));
        }

        @Override
        public Secret getSecret(String namespace, String name) {
            return secretByKey.get(secretKey(namespace, name));
        }

        @Override
        public Secret applySecret(Secret secret) {
            if (secretApplyFailure != null) {
                throw secretApplyFailure;
            }
            secretApplyCount++;
            secretByKey.put(secretKey(secret.getMetadata().getNamespace(), secret.getMetadata().getName()), secret);
            return secret;
        }

        @Override
        public ConfigMap getConfigMap(String namespace, String name) {
            if (configMapGetFailure != null) {
                throw configMapGetFailure;
            }
            return configMapByKey.get(configMapKey(namespace, name));
        }

        @Override
        public ConfigMap applyConfigMap(ConfigMap configMap) {
            if (configMapApplyFailure != null) {
                throw configMapApplyFailure;
            }
            configMapApplyCount++;
            configMapByKey.put(configMapKey(configMap.getMetadata().getNamespace(), configMap.getMetadata().getName()), configMap);
            return configMap;
        }

        @Override
        public void deleteConfigMap(String namespace, String name) {
            if (configMapDeleteFailure != null) {
                throw configMapDeleteFailure;
            }
            configMapDeleteCount++;
            configMapByKey.remove(configMapKey(namespace, name));
        }

        @Override
        public void deleteSecret(String namespace, String name) {
            if (secretDeleteFailure != null) {
                throw secretDeleteFailure;
            }
            secretDeleteCount++;
            secretByKey.remove(secretKey(namespace, name));
        }

        @Override
        public Pod getPod(String namespace, String name) {
            return podByKey.get(podKey(namespace, name));
        }

        @Override
        public void deletePod(String namespace, String name) {
            if (podDeleteFailure != null) {
                throw podDeleteFailure;
            }
            podDeleteCount++;
            podByKey.remove(podKey(namespace, name));
        }

        @Override
        public List<Pod> listPods(String namespace, Map<String, String> labels) {
            return new ArrayList<>(podByKey.values());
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
