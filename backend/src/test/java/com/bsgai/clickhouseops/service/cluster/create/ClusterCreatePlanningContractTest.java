package com.bsgai.clickhouseops.service.cluster.create;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.client.kubernetes.KubernetesLabels;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceComponent;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetApplyRequest;
import com.bsgai.clickhouseops.model.resource.ClusterResourceComponent;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class ClusterCreatePlanningContractTest {

    private static final String CLUSTER_ID = "cluster-0204-a";
    private static final Pattern PASSWORD_PATTERN = Pattern.compile("[A-Za-z0-9_-]{32}");
    private static final Pattern AES_KEY_PATTERN = Pattern.compile("[0-9a-f]{32}");

    private final ClusterCreatePlanner planner = new ClusterCreatePlanner(() -> CLUSTER_ID);

    @Test
    void commandValidatesDnsNamesReplicaCountQuantitiesAndNormalizesStorageClass() {
        assertThatThrownBy(() -> command("bad_Name", "analytics", 2, "500m", "2Gi", "100Gi", null, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");
        assertThatThrownBy(() -> command("ch-prod", "bad_namespace", 2, "500m", "2Gi", "100Gi", null, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("namespace");
        assertThatThrownBy(() -> command("ch-prod", "analytics", 4, "500m", "2Gi", "100Gi", null, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("clickHouseReplicas");
        assertThatThrownBy(() -> command("ch-prod", "analytics", 2, "not a quantity", "2Gi", "100Gi", null, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("clickHouseCpu");
        assertThatThrownBy(() -> command("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "analytics", 2, "500m", "2Gi", "100Gi", null, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");

        ClusterCreateCommand valid =
                command("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "analytics", 3, "750m", "4Gi", "200Gi", " fast ", true);

        assertThat(valid.name()).hasSize(39);
        assertThat(valid.storageClass()).isEqualTo("fast");
    }

    @Test
    void planBuildsNamesResourceRefsAndStableTaskStepsWithoutSensitiveValues() {
        ClusterCreatePlan plan =
                planner.createPlan(command("ch-prod", "analytics", 2, "500m", "2Gi", "100Gi", "fast", true));

        assertThat(plan.clusterId()).isEqualTo(CLUSTER_ID);
        assertThat(plan.clusterName()).isEqualTo("ch-prod");
        assertThat(plan.namespace()).isEqualTo("analytics");
        assertThat(plan.clickHouseVersion()).isEqualTo("26.3.9.8");
        assertThat(plan.clickHouseReplicas()).isEqualTo(2);
        assertThat(plan.keeperReplicas()).isEqualTo(3);
        assertThat(plan.names()).satisfies(names -> {
            assertThat(names.keeperUnitSetName()).isEqualTo("ch-prod-keeper");
            assertThat(names.clickHouseUnitSetName()).isEqualTo("ch-prod-clickhouse");
            assertThat(names.credentialSecretName()).isEqualTo("ch-prod-credentials");
            assertThat(names.unitAgentAesSecretName()).isEqualTo("ch-prod-agent-aes");
            assertThat(names.clickHouseConfigTemplateName()).isEqualTo("ch-prod-clickhouse-config-template");
            assertThat(names.keeperServiceNameForClickHouse()).isEqualTo("ch-prod-keeper");
        });
        assertThat(plan.plannedResourceRefs())
                .extracting(ref -> ref.kind() + ":" + ref.component().databaseValue() + ":" + ref.name())
                .containsExactly(
                        "UnitSet:keeper:ch-prod-keeper",
                        "UnitSet:clickhouse:ch-prod-clickhouse",
                        "Secret:cluster:ch-prod-credentials",
                        "Secret:cluster:ch-prod-agent-aes",
                        "ConfigMap:cluster:ch-prod-clickhouse-config-template");
        assertThat(plan.taskStepPlan())
                .extracting(TaskStepPlan::stepCode)
                .containsExactly(
                        "WRITE_RUNTIME_SECRETS",
                        "CREATE_KEEPER_UNITSET",
                        "WAIT_KEEPER_READY",
                        "APPLY_CLICKHOUSE_CONFIG_TEMPLATE",
                        "CREATE_CLICKHOUSE_UNITSET",
                        "WAIT_CLICKHOUSE_READY",
                        "VERIFY_CLICKHOUSE_CREDENTIAL",
                        "MARK_CLUSTER_RUNNING");
        assertThat(plan.taskStepPlan().getFirst().target())
                .isEqualTo("secret:ch-prod-credentials,secret:ch-prod-agent-aes");
        assertThat(plan.taskStepPlan().get(3).target()).isEqualTo("configmap:ch-prod-clickhouse-config-template");
        assertThat(plan.toString()).doesNotContain("password", "data.password", "data.AES_SECRET_KEY");
    }

    @Test
    @SuppressWarnings("unchecked")
    void unitSetRequestsMatchKeeperAndClickHouseManifestContract() {
        ClusterCreatePlan plan =
                planner.createPlan(command("ch-prod", "analytics", 3, "750m", "4Gi", "250Gi", "fast", true));

        KubernetesUnitSetApplyRequest keeper = plan.keeperUnitSetApplyRequest();
        assertThat(keeper.apiVersion()).isEqualTo("upm.syntropycloud.io/v1alpha2");
        assertThat(keeper.namespace()).isEqualTo("analytics");
        assertThat(keeper.name()).isEqualTo("ch-prod-keeper");
        assertThat(keeper.component()).isEqualTo(KubernetesResourceComponent.KEEPER);
        assertThat(keeper.labels()).containsAllEntriesOf(Map.of(
                "upm.api/service-group.name", "ch-prod",
                "upm.api/service-group.type", "clickhouse-sg",
                "upm.api/service.type", "clickhouse-keeper"));
        assertThat(keeper.spec()).containsEntry("type", "clickhouse-keeper")
                .containsEntry("version", "26.3.9.8")
                .containsEntry("units", 3);
        assertThat((Map<String, Object>) keeper.spec().get("resources")).isEqualTo(Map.of(
                "requests", Map.of("cpu", "250m", "memory", "512Mi"),
                "limits", Map.of("cpu", "1", "memory", "2Gi")));
        assertThat((List<Map<String, Object>>) keeper.spec().get("storage")).singleElement()
                .satisfies(storage -> assertThat(storage)
                        .containsEntry("name", "data")
                        .containsEntry("size", "10Gi")
                        .containsEntry("mountPath", "/var/lib/clickhouse-keeper")
                        .containsEntry("storageClassName", "fast"));
        assertThat((List<Map<String, Object>>) keeper.spec().get("emptyDir")).singleElement()
                .satisfies(emptyDir -> assertThat(emptyDir)
                        .containsEntry("name", "log")
                        .containsEntry("size", "1Gi")
                        .containsEntry("mountPath", "/var/log/clickhouse-keeper"));
        assertThat((Map<String, Object>) keeper.spec().get("unitService")).containsEntry("type", "ClusterIP");
        assertThat((List<Map<String, Object>>) keeper.spec().get("env")).containsExactly(aesEnv("ch-prod-agent-aes"));

        KubernetesUnitSetApplyRequest clickHouse = plan.clickHouseUnitSetApplyRequest();
        assertThat(clickHouse.name()).isEqualTo("ch-prod-clickhouse");
        assertThat(clickHouse.component()).isEqualTo(KubernetesResourceComponent.CLICKHOUSE);
        assertThat(clickHouse.annotations())
                .containsEntry("upm.api/clickhouse-keeper.service-name", "ch-prod-keeper");
        assertThat(clickHouse.labels()).containsAllEntriesOf(Map.of(
                "upm.api/service-group.name", "ch-prod",
                "upm.api/service-group.type", "clickhouse-sg",
                "upm.api/service.type", "clickhouse"));
        assertThat(clickHouse.spec()).containsEntry("type", "clickhouse")
                .containsEntry("version", "26.3.9.8")
                .containsEntry("units", 3);
        assertThat((Map<String, Object>) clickHouse.spec().get("resources")).isEqualTo(Map.of(
                "requests", Map.of("cpu", "750m", "memory", "4Gi"),
                "limits", Map.of("cpu", "750m", "memory", "4Gi")));
        assertThat((List<Map<String, Object>>) clickHouse.spec().get("storage")).singleElement()
                .satisfies(storage -> assertThat(storage)
                        .containsEntry("name", "data")
                        .containsEntry("size", "250Gi")
                        .containsEntry("mountPath", "/var/lib/clickhouse")
                        .containsEntry("storageClassName", "fast"));
        assertThat((List<Map<String, Object>>) clickHouse.spec().get("emptyDir")).singleElement()
                .satisfies(emptyDir -> assertThat(emptyDir)
                        .containsEntry("name", "log")
                        .containsEntry("size", "1Gi")
                        .containsEntry("mountPath", "/var/log/clickhouse"));
        assertThat((List<Map<String, Object>>) clickHouse.spec().get("env")).containsExactly(aesEnv("ch-prod-agent-aes"));
        assertThat((Map<String, Object>) clickHouse.spec().get("podMonitor")).containsEntry("enable", true)
                .doesNotContainKey("endpoints");
    }

    @Test
    void storageClassAndMonitoringCanBeOmittedFromUnitSetSpec() {
        ClusterCreatePlan plan =
                planner.createPlan(command("ch-prod", "analytics", 2, "500m", "2Gi", "100Gi", " ", false));

        assertThat(firstStorage(plan.keeperUnitSetApplyRequest())).doesNotContainKey("storageClassName");
        assertThat(firstStorage(plan.clickHouseUnitSetApplyRequest())).doesNotContainKey("storageClassName");
        assertThat(plan.clickHouseUnitSetApplyRequest().spec()).doesNotContainKey("podMonitor");
    }

    @Test
    void secretAndConfigTemplateReferencesCarryOnlyMetadataLabelsAndVersionAnnotation() {
        ClusterCreatePlan plan =
                planner.createPlan(command("ch-prod", "analytics", 2, "500m", "2Gi", "100Gi", null, false));

        ClusterSecretRef credential = plan.credentialSecretRef();
        assertThat(credential.namespace()).isEqualTo("analytics");
        assertThat(credential.name()).isEqualTo("ch-prod-credentials");
        assertThat(credential.component()).isEqualTo(ClusterResourceComponent.CLUSTER);
        assertThat(credential.type()).isEqualTo("Opaque");
        assertThat(credential.dataKey()).isEqualTo("password");
        assertThat(credential.labels()).containsAllEntriesOf(ownershipLabels("ch-prod"));
        assertThat(credential.toString()).doesNotContain("password");

        ClusterSecretRef aes = plan.unitAgentAesSecretRef();
        assertThat(aes.name()).isEqualTo("ch-prod-agent-aes");
        assertThat(aes.component()).isEqualTo(ClusterResourceComponent.CLUSTER);
        assertThat(aes.dataKey()).isEqualTo("AES_SECRET_KEY");
        assertThat(aes.labels()).containsAllEntriesOf(ownershipLabels("ch-prod"));
        assertThat(aes.toString()).doesNotContain("AES_SECRET_KEY");

        ClusterConfigTemplateRef configTemplate = plan.clickHouseConfigTemplateRef();
        assertThat(configTemplate.namespace()).isEqualTo("analytics");
        assertThat(configTemplate.name()).isEqualTo("ch-prod-clickhouse-config-template");
        assertThat(configTemplate.component()).isEqualTo(ClusterResourceComponent.CLUSTER);
        assertThat(configTemplate.sourcePackageNamespaceProperty())
                .isEqualTo("clickhouse-ops.cluster-create.package-namespace");
        assertThat(configTemplate.defaultSourcePackageNamespace()).isEqualTo("upm-system");
        assertThat(configTemplate.sourceConfigMapName()).isEqualTo("clickhouse-26.3.9.8-config-template");
        assertThat(configTemplate.labels()).containsAllEntriesOf(ownershipLabels("ch-prod"));
        assertThat(configTemplate.annotations())
                .containsEntry("kubectl.kubernetes.io/default-container-version", "26.3.9.8");
    }

    @Test
    void sensitiveGeneratorsReturnRuntimeOnlyValuesWithFixedShape() {
        ClusterSensitiveValueGenerator generator = new ClusterSensitiveValueGenerator();

        String password = generator.generateInitialPassword();
        String anotherPassword = generator.generateInitialPassword();
        String aesKey = generator.generateUnitAgentAesKey();
        String anotherAesKey = generator.generateUnitAgentAesKey();

        assertThat(password).matches(PASSWORD_PATTERN);
        assertThat(anotherPassword).matches(PASSWORD_PATTERN).isNotEqualTo(password);
        assertThat(aesKey).matches(AES_KEY_PATTERN);
        assertThat(anotherAesKey).matches(AES_KEY_PATTERN).isNotEqualTo(aesKey);
        ClusterCreatePlan plan =
                planner.createPlan(command("ch-prod", "analytics", 2, "500m", "2Gi", "100Gi", null, false));
        assertThat(plan.toString()).doesNotContain(password, aesKey);
    }

    @Test
    void boundaryDoesNotAddUnsafeRestApiMigrationOrProductionDependency() throws IOException {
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
        assertThat(Files.readString(Path.of("pom.xml"))).doesNotContain("kubernetes-server-mock");
    }

    private ClusterCreateCommand command(
            String name,
            String namespace,
            int replicas,
            String cpu,
            String memory,
            String disk,
            String storageClass,
            boolean monitoringEnabled) {
        return new ClusterCreateCommand(name, namespace, replicas, cpu, memory, disk, storageClass, monitoringEnabled);
    }

    private Map<String, Object> aesEnv(String secretName) {
        return Map.of(
                "name", "AES_SECRET_KEY",
                "valueFrom", Map.of("secretKeyRef", Map.of("name", secretName, "key", "AES_SECRET_KEY")));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> firstStorage(KubernetesUnitSetApplyRequest request) {
        return ((List<Map<String, Object>>) request.spec().get("storage")).getFirst();
    }

    private Map<String, String> ownershipLabels(String clusterName) {
        return Map.of(
                KubernetesLabels.MANAGED_BY, KubernetesLabels.MANAGED_BY_VALUE,
                KubernetesLabels.CLUSTER_ID, CLUSTER_ID,
                KubernetesLabels.CLUSTER_NAME, clusterName,
                KubernetesLabels.COMPONENT, "cluster");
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

    private String read(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to inspect source file", exception);
        }
    }
}
