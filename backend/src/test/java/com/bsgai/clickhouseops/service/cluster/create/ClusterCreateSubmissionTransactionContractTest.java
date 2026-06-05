package com.bsgai.clickhouseops.service.cluster.create;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesClusterResourcesSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesEventSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesExistingResource;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesReadinessSnapshot;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesResourceRef;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesUnitSetSnapshot;
import com.bsgai.clickhouseops.dto.cluster.create.CreateClusterRequest;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.service.task.TaskCommandService;
import com.bsgai.clickhouseops.support.MySqlContainerSupport;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ClusterCreateSubmissionTransactionContractTest extends MySqlContainerSupport {

    @Autowired
    private ClusterCreateCommandService service;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void taskCreationFailureRollsBackClusterAndResourceRefs() {
        assertThatThrownBy(() -> service.create(new CreateClusterRequest(
                        "rollback-ch",
                        "rollback-ns",
                        2,
                        "500m",
                        "2Gi",
                        "100Gi",
                        null,
                        true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("task insert failed");

        assertThat(count("clusters", "id", "cluster-rollback")).isZero();
        assertThat(count("credentials", "cluster_id", "cluster-rollback")).isZero();
        assertThat(count("cluster_resources", "cluster_id", "cluster-rollback")).isZero();
        assertThat(count("operation_tasks", "cluster_id", "cluster-rollback")).isZero();
    }

    private int count(String table, String column, String value) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from " + table + " where " + column + " = ?",
                Integer.class,
                value);
        return count == null ? 0 : count;
    }

    @TestConfiguration
    static class TransactionTestConfiguration {
        @Bean
        @Primary
        ClusterCreatePlanner fixedPlanner() {
            return new ClusterCreatePlanner(() -> "cluster-rollback");
        }

        @Bean
        @Primary
        KubernetesAdapter fakeKubernetesAdapter() {
            return new PreflightOnlyKubernetesAdapter();
        }

        @Bean
        @Primary
        TaskCommandService failingTaskCommandService() {
            return new FailingTaskCommandService();
        }
    }

    public static class FailingTaskCommandService extends TaskCommandService {
        public FailingTaskCommandService() {
            super(null, null, null, null, null);
        }

        @Override
        public OperationTask createTask(
                String clusterId,
                OperationTaskType type,
                JsonNode params,
                List<TaskStepPlan> plannedSteps,
                Duration timeout) {
            throw new IllegalStateException("task insert failed");
        }
    }

    private static final class PreflightOnlyKubernetesAdapter implements KubernetesAdapter {
        @Override
        public ExternalSystem system() {
            return ExternalSystem.KUBERNETES;
        }

        @Override
        public void validateConfiguration() {
        }

        @Override
        public boolean namespaceExists(String namespace) {
            return true;
        }

        @Override
        public List<KubernetesExistingResource> findExistingResources(
                String namespace,
                List<KubernetesResourceRef> resourceRefs) {
            return List.of();
        }

        @Override
        public Map<String, KubernetesReadinessSnapshot> readReadiness(
                List<KubernetesClusterRef> clusters,
                Map<String, List<KubernetesResourceRef>> resourcesByClusterId) {
            return Map.of();
        }

        @Override
        public List<KubernetesUnitSetSnapshot> readUnitSets(List<KubernetesResourceRef> unitSetRefs) {
            return List.of();
        }

        @Override
        public KubernetesClusterResourcesSnapshot readResources(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs) {
            return KubernetesClusterResourcesSnapshot.empty();
        }

        @Override
        public List<KubernetesEventSnapshot> readEvents(
                KubernetesClusterRef cluster,
                List<KubernetesResourceRef> topLevelResourceRefs,
                int limit) {
            return List.of();
        }

        @Override
        public void close() {
        }
    }
}
