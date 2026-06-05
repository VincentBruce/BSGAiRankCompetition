package com.bsgai.clickhouseops.service.cluster.delete;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.service.task.TaskCommandService;
import com.bsgai.clickhouseops.support.MySqlContainerSupport;
import com.bsgai.clickhouseops.task.TaskStepPlan;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ClusterDeleteSubmissionTransactionContractTest extends MySqlContainerSupport {

    @Autowired
    private ClusterDeleteCommandService service;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void taskCreationFailureRollsBackDeletingLifecycle() {
        seedRunningCluster();

        assertThatThrownBy(() -> service.delete("cluster-delete-rollback"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("task insert failed");

        assertThat(lifecycle("cluster-delete-rollback")).isEqualTo("RUNNING");
        assertThat(countTasks("cluster-delete-rollback")).isZero();
    }

    private void seedRunningCluster() {
        jdbcTemplate.update(
                """
                insert into clusters (
                    id, name, namespace, ch_version, ch_replicas, keeper_replicas,
                    ch_cpu, ch_memory, ch_disk_size, storage_class, monitoring_enabled,
                    lifecycle_phase, created_at, updated_at, deleted_at
                ) values (
                    'cluster-delete-rollback', 'delete-rollback-ch', 'delete-rollback-ns', '26.3.9.8', 2, 3,
                    '500m', '2Gi', '100Gi', null, true,
                    'RUNNING', now(3), now(3), null
                )
                """);
    }

    private String lifecycle(String clusterId) {
        return jdbcTemplate.queryForObject(
                "select lifecycle_phase from clusters where id = ?",
                String.class,
                clusterId);
    }

    private int countTasks(String clusterId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from operation_tasks where cluster_id = ?",
                Integer.class,
                clusterId);
        return count == null ? 0 : count;
    }

    @TestConfiguration
    static class TransactionTestConfiguration {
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
}
