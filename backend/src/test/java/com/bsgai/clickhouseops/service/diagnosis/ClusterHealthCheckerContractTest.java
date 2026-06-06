package com.bsgai.clickhouseops.service.diagnosis;

import static org.assertj.core.api.Assertions.assertThat;

import com.bsgai.clickhouseops.client.clickhouse.ClickHouseConnectionTarget;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseRow;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseSqlExecutor;
import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterResourcesSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesEventSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesPodSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretReadRequest;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesSecretValue;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.client.prometheus.PrometheusAdapter;
import com.bsgai.clickhouseops.client.prometheus.PrometheusQueryResponse;
import com.bsgai.clickhouseops.model.credential.Credential;
import com.bsgai.clickhouseops.model.credential.CredentialStatus;
import com.bsgai.clickhouseops.model.resource.ClusterResource;
import com.bsgai.clickhouseops.model.resource.ClusterResourceComponent;
import com.bsgai.clickhouseops.repository.credential.CredentialRepository;
import com.bsgai.clickhouseops.repository.resource.ClusterResourceRepository;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateProperties;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

class ClusterHealthCheckerContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 6, 6, 10, 0);

    private final FakeResourceRepository resourceRepository = new FakeResourceRepository();
    private final FakeCredentialRepository credentialRepository = new FakeCredentialRepository();
    private final FakeKubernetesAdapter kubernetesAdapter = new FakeKubernetesAdapter();
    private final FakeSqlExecutor sqlExecutor = new FakeSqlExecutor();
    private final FakePrometheusAdapter prometheusAdapter = new FakePrometheusAdapter();
    private final ClusterHealthChecker checker = new DefaultClusterHealthChecker(
            resourceRepository,
            credentialRepository,
            kubernetesAdapter,
            sqlExecutor,
            prometheusAdapter,
            clusterCreateProperties());

    @BeforeEach
    void setUp() {
        credentialRepository.credential = Optional.of(credential(CredentialStatus.ACTIVE));
        kubernetesAdapter.secretValue = Optional.of(new KubernetesSecretValue("runtime-password", "rv-1"));
        prometheusAdapter.response = prometheus(false);
    }

    @Test
    void returnsSixNeutralChecksWithoutDiagnosisPersistenceFieldsOrSensitiveEvidence() {
        List<HealthCheckResult> results = checker.check(request(2));

        assertThat(results)
                .extracting(HealthCheckResult::checkKey)
                .containsExactly(
                        "K8S_UNITSET_READY",
                        "K8S_POD_READY",
                        "CLICKHOUSE_LOGIN",
                        "CLICKHOUSE_REPLICA_STATUS",
                        "KEEPER_UNITSET_READY",
                        "PROMETHEUS_AVAILABLE");
        assertThat(results)
                .extracting(HealthCheckResult::status)
                .containsExactly(
                        HealthCheckStatus.PASS,
                        HealthCheckStatus.PASS,
                        HealthCheckStatus.PASS,
                        HealthCheckStatus.PASS,
                        HealthCheckStatus.PASS,
                        HealthCheckStatus.WARN);
        assertThat(results.toString())
                .doesNotContain("diagnosisId")
                .doesNotContain("seq")
                .doesNotContain("layer")
                .doesNotContain("runtime-password")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT 1")
                .doesNotContain("system.replicas");
    }

    @Test
    void expectedReplicasComesFromRequestInsteadOfPersistedDiagnosisContext() {
        List<HealthCheckResult> results = checker.check(request(3));

        HealthCheckResult unitSetReady = result(results, "K8S_UNITSET_READY");
        assertThat(unitSetReady.status()).isEqualTo(HealthCheckStatus.FAIL);
        assertThat(unitSetReady.reasonCode()).isEqualTo("EXPECTED_REPLICAS_NOT_READY");
        assertThat(unitSetReady.evidence().toString())
                .contains("\"expectedClickHouseUnits\":3")
                .contains("\"readyClickHouseUnits\":2");
    }

    @Test
    void resettingCredentialWarnsWithoutReadingSecretOrRunningSql() {
        credentialRepository.credential = Optional.of(credential(CredentialStatus.RESETTING));

        List<HealthCheckResult> results = checker.check(request(2));

        assertThat(result(results, "CLICKHOUSE_LOGIN").status()).isEqualTo(HealthCheckStatus.WARN);
        assertThat(result(results, "CLICKHOUSE_LOGIN").reasonCode()).isEqualTo("CREDENTIAL_RESET_IN_PROGRESS");
        assertThat(result(results, "CLICKHOUSE_REPLICA_STATUS").status()).isEqualTo(HealthCheckStatus.WARN);
        assertThat(kubernetesAdapter.calls).doesNotContain("readSecret:ch-a-credentials");
        assertThat(sqlExecutor.calls).isEmpty();
    }

    private HealthCheckRequest request(int expectedReplicas) {
        return new HealthCheckRequest("cluster-a", "ch-a", "analytics", expectedReplicas, 3);
    }

    private HealthCheckResult result(List<HealthCheckResult> results, String checkKey) {
        return results.stream()
                .filter(result -> checkKey.equals(result.checkKey()))
                .findFirst()
                .orElseThrow();
    }

    private Credential credential(CredentialStatus status) {
        return new Credential(
                "credential-a",
                "cluster-a",
                "admin",
                "analytics",
                "ch-a-credentials",
                "password",
                status,
                null,
                null,
                null,
                NOW.minusHours(1),
                NOW.minusHours(1));
    }

    private ClusterCreateProperties clusterCreateProperties() {
        ClusterCreateProperties properties = new ClusterCreateProperties();
        properties.setJdbcUrlTemplate("jdbc:clickhouse://{unitName}.{headlessService}.{namespace}:8123/default");
        return properties;
    }

    private static PrometheusQueryResponse prometheus(boolean hasData) {
        ObjectNode root = JSON.objectNode();
        root.put("status", "success");
        ObjectNode data = JSON.objectNode();
        var result = JSON.arrayNode();
        if (hasData) {
            result.add(JSON.objectNode().put("metric", "up"));
        }
        data.set("result", result);
        root.set("data", data);
        return new PrometheusQueryResponse(root);
    }

    private static ClusterResource resource(String id, String clusterId, String kind, String name, ClusterResourceComponent component) {
        return new ClusterResource(id, clusterId, kind, "upm.syntropycloud.io/v1alpha2", name, "analytics", component, NOW);
    }

    private static final class FakeResourceRepository extends ClusterResourceRepository {
        private FakeResourceRepository() {
            super(null);
        }

        @Override
        public List<ClusterResource> findByClusterId(String clusterId) {
            return List.of(
                    resource("resource-ch", clusterId, "UnitSet", "ch-a-clickhouse", ClusterResourceComponent.CLICKHOUSE),
                    resource("resource-keeper", clusterId, "UnitSet", "ch-a-keeper", ClusterResourceComponent.KEEPER));
        }
    }

    private static final class FakeCredentialRepository extends CredentialRepository {
        private Optional<Credential> credential = Optional.empty();

        private FakeCredentialRepository() {
            super(null);
        }

        @Override
        public Optional<Credential> findByClusterId(String clusterId) {
            return credential;
        }
    }

    private static final class FakeKubernetesAdapter implements KubernetesAdapter {
        private final List<String> calls = new ArrayList<>();
        private Optional<KubernetesSecretValue> secretValue = Optional.empty();

        @Override
        public ExternalSystem system() {
            return ExternalSystem.KUBERNETES;
        }

        @Override
        public void validateConfiguration() {
        }

        @Override
        public Map<String, KubernetesReadinessSnapshot> readReadiness(
                List<KubernetesClusterRef> clusters,
                Map<String, List<KubernetesResourceRef>> resourcesByClusterId) {
            calls.add("readReadiness");
            return Map.of("cluster-a", new KubernetesReadinessSnapshot(true, 2, 3));
        }

        @Override
        public List<KubernetesUnitSetSnapshot> readUnitSets(List<KubernetesResourceRef> unitSetRefs) {
            return List.of();
        }

        @Override
        public KubernetesClusterResourcesSnapshot readResources(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs) {
            calls.add("readResources");
            return new KubernetesClusterResourcesSnapshot(
                    List.of(),
                    List.of(),
                    List.of(
                            new KubernetesPodSnapshot("CLICKHOUSE", "ch-a-clickhouse-0", "analytics", "Running", true, 0, "node-a", null),
                            new KubernetesPodSnapshot("CLICKHOUSE", "ch-a-clickhouse-1", "analytics", "Running", true, 0, "node-b", null)),
                    List.of(),
                    List.of(),
                    List.of(),
                    0);
        }

        @Override
        public List<KubernetesEventSnapshot> readEvents(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs,
                int limit) {
            return List.of();
        }

        @Override
        public Optional<KubernetesSecretValue> readSecretValue(KubernetesSecretReadRequest request) {
            calls.add("readSecret:" + request.name());
            return secretValue;
        }

        @Override
        public void close() {
        }
    }

    private static final class FakeSqlExecutor implements ClickHouseSqlExecutor {
        private final List<String> calls = new ArrayList<>();

        @Override
        public List<ClickHouseRow> query(ClickHouseConnectionTarget target, String requestText) {
            if ("SELECT 1".equals(requestText)) {
                calls.add("query:" + target.credential() + ":SELECT_ONE");
                return List.of(new ClickHouseRow(Map.of("1", 1)));
            }
            calls.add("query:" + target.credential() + ":REPLICA_STATUS");
            return List.of(new ClickHouseRow(Map.of("unhealthy", 0L)));
        }

        @Override
        public int update(ClickHouseConnectionTarget target, String requestText) {
            throw new UnsupportedOperationException("health checks must not mutate ClickHouse");
        }
    }

    private static final class FakePrometheusAdapter implements PrometheusAdapter {
        private PrometheusQueryResponse response;

        @Override
        public PrometheusQueryResponse instantQuery(String query) {
            assertThat(query).isEqualTo("up");
            return response;
        }

        @Override
        public PrometheusQueryResponse rangeQuery(String query, Instant start, Instant end, Duration step) {
            throw new UnsupportedOperationException("health checks must not use range queries");
        }
    }
}
