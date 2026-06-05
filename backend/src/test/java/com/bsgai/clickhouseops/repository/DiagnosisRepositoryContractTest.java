package com.bsgai.clickhouseops.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItem;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemLayer;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemSource;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRun;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRunStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisVerdict;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisItemRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisRunPage;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisRunRepository;
import com.bsgai.clickhouseops.repository.support.RepositoryIntegrityException;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.support.MySqlContainerSupport;
import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class DiagnosisRepositoryContractTest extends MySqlContainerSupport {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    @Autowired
    private ClusterRepository clusterRepository;

    @Autowired
    private OperationTaskRepository taskRepository;

    @Autowired
    private DiagnosisRunRepository runRepository;

    @Autowired
    private DiagnosisItemRepository itemRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void schemaAddsDiagnosisTablesWithoutPhysicalForeignKeysOrSensitiveColumns() {
        assertThat(tableNames()).contains("diagnosis_runs", "diagnosis_items");
        assertThat(columnNames("diagnosis_runs"))
                .contains("cluster_id", "task_id", "summary_json", "started_at", "finished_at")
                .noneMatch(column -> column.contains("password"))
                .noneMatch(column -> column.contains("secret"))
                .noneMatch(column -> column.contains("credential"));
        assertThat(columnNames("diagnosis_items"))
                .contains("diagnosis_id", "check_key", "reason_code", "evidence_json")
                .noneMatch(column -> column.contains("password"))
                .noneMatch(column -> column.contains("secret"))
                .noneMatch(column -> column.contains("credential"));
        assertThat(foreignKeyCount("diagnosis_runs")).isZero();
        assertThat(foreignKeyCount("diagnosis_items")).isZero();
    }

    @Test
    void runRepositoryLocksActiveClusterAndEnforcesTaskIdUniqueAndEnumChecks() {
        Cluster cluster = cluster("cluster-diagnosis-" + suffix(), ClusterLifecyclePhase.RUNNING);
        clusterRepository.insert(cluster);
        OperationTask task = task("task-diagnosis-" + suffix(), cluster.id(), OperationTaskStatus.PENDING);
        taskRepository.insert(task);

        DiagnosisRun run = run("diag-a-" + suffix(), cluster.id(), task.id(), DiagnosisRunStatus.PENDING);
        runRepository.insert(run);

        assertThat(runRepository.findById(run.id())).hasValue(run);
        assertThat(runRepository.findByTaskId(task.id())).hasValue(run);
        assertThat(runRepository.findActiveByClusterId(cluster.id())).hasValue(run);
        assertThatThrownBy(() -> runRepository.insert(run(
                        "diag-duplicate-task-" + suffix(),
                        cluster.id(),
                        task.id(),
                        DiagnosisRunStatus.PENDING)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> runRepository.insert(run(
                        "diag-missing-parent-" + suffix(),
                        "missing-cluster",
                        task.id(),
                        DiagnosisRunStatus.PENDING)))
                .isInstanceOf(RepositoryIntegrityException.class);

        clusterRepository.softDelete(cluster.id(), at(50));
        assertThatThrownBy(() -> runRepository.insert(run(
                        "diag-deleted-parent-" + suffix(),
                        cluster.id(),
                        task.id(),
                        DiagnosisRunStatus.PENDING)))
                .isInstanceOf(RepositoryIntegrityException.class);

        assertThatThrownBy(() -> insertRunWithStatus(run.id() + "-bad", cluster.id(), task.id(), "BROKEN"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertRunWithVerdict(run.id() + "-bad-verdict", cluster.id(), task.id(), "BROKEN"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void itemRepositoryOrdersBySequenceEnforcesUniqueCheckKeyAndRejectsInvalidEnums() {
        Cluster cluster = cluster("cluster-diagnosis-items-" + suffix(), ClusterLifecyclePhase.RUNNING);
        clusterRepository.insert(cluster);
        OperationTask task = task("task-diagnosis-items-" + suffix(), cluster.id(), OperationTaskStatus.PENDING);
        taskRepository.insert(task);
        DiagnosisRun run = run("diag-items-" + suffix(), cluster.id(), task.id(), DiagnosisRunStatus.RUNNING);
        runRepository.insert(run);

        DiagnosisItem second = item("item-b-" + suffix(), run.id(), 2, "K8S_POD_READY", DiagnosisItemStatus.WARN);
        DiagnosisItem first = item("item-a-" + suffix(), run.id(), 1, "K8S_UNITSET_READY", DiagnosisItemStatus.PASS);
        itemRepository.insert(second);
        itemRepository.insert(first);

        assertThat(itemRepository.findByDiagnosisId(run.id())).containsExactly(first, second);
        assertThatThrownBy(() -> itemRepository.insert(item(
                        "item-duplicate-" + suffix(),
                        run.id(),
                        3,
                        "K8S_UNITSET_READY",
                        DiagnosisItemStatus.FAIL)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> itemRepository.insert(item(
                        "item-missing-parent-" + suffix(),
                        "missing-diagnosis",
                        1,
                        "K8S_UNITSET_READY",
                        DiagnosisItemStatus.PASS)))
                .isInstanceOf(RepositoryIntegrityException.class);

        assertThatThrownBy(() -> insertItemWithLayer(run.id(), "BROKEN"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertItemWithStatus(run.id(), "BROKEN"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertItemWithSource(run.id(), "BROKEN"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void repositoryRejectsSensitiveSummaryEvidenceAndFailureReasonLikePayloads() {
        Cluster cluster = cluster("cluster-diagnosis-sensitive-" + suffix(), ClusterLifecyclePhase.RUNNING);
        clusterRepository.insert(cluster);
        OperationTask task = task("task-diagnosis-sensitive-" + suffix(), cluster.id(), OperationTaskStatus.PENDING);
        taskRepository.insert(task);
        DiagnosisRun run = run(
                "diag-sensitive-" + suffix(),
                cluster.id(),
                task.id(),
                DiagnosisRunStatus.FAILED,
                sensitiveJson("password"));

        assertThatThrownBy(() -> runRepository.insert(run))
                .isInstanceOf(IllegalArgumentException.class);

        DiagnosisRun safeRun = run(
                "diag-safe-" + suffix(),
                cluster.id(),
                task.id(),
                DiagnosisRunStatus.PENDING);
        runRepository.insert(safeRun);
        assertThatThrownBy(() -> itemRepository.insert(new DiagnosisItem(
                        "item-sensitive-" + suffix(),
                        safeRun.id(),
                        1,
                        DiagnosisItemLayer.KUBERNETES,
                        "K8S_UNITSET_READY",
                        DiagnosisItemStatus.FAIL,
                        DiagnosisItemSource.COLLECTION_FAILED,
                        "K8S_READ_FAILED",
                        sensitiveJson("jdbc:clickhouse://admin:raw@host/default"),
                        at(0))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void runPagesSortNewestFirstAndDetailHistorySurvivesDeletedCluster() {
        Cluster cluster = cluster("cluster-diagnosis-page-" + suffix(), ClusterLifecyclePhase.RUNNING);
        clusterRepository.insert(cluster);
        OperationTask olderTask = task("task-diagnosis-old-" + suffix(), cluster.id(), OperationTaskStatus.SUCCEEDED, at(1));
        OperationTask newerTask = task("task-diagnosis-new-" + suffix(), cluster.id(), OperationTaskStatus.SUCCEEDED, at(2));
        taskRepository.insert(olderTask);
        taskRepository.insert(newerTask);
        DiagnosisRun older = run(
                "diag-old-" + suffix(),
                cluster.id(),
                olderTask.id(),
                DiagnosisRunStatus.SUCCEEDED,
                DiagnosisVerdict.PASS,
                counts(6, 0, 0),
                at(1));
        DiagnosisRun newer = run(
                "diag-new-" + suffix(),
                cluster.id(),
                newerTask.id(),
                DiagnosisRunStatus.SUCCEEDED,
                DiagnosisVerdict.WARN,
                counts(5, 1, 0),
                at(2));
        runRepository.insert(older);
        runRepository.insert(newer);

        DiagnosisRunPage page = runRepository.findPageByClusterId(cluster.id(), 1, 20);

        assertThat(page.total()).isEqualTo(2);
        assertThat(page.items()).extracting(DiagnosisRun::id).containsExactly(newer.id(), older.id());

        clusterRepository.softDelete(cluster.id(), at(50));
        assertThat(runRepository.findById(newer.id())).hasValue(newer);
        assertThat(runRepository.findPageByClusterId(cluster.id(), 1, 20).items())
                .extracting(DiagnosisRun::id)
                .containsExactly(newer.id(), older.id());
    }

    @Test
    void runRepositoryExposesOnlyGuardedTerminalTransitions() {
        assertThat(DiagnosisRunRepository.class.getDeclaredMethods())
                .extracting(Method::getName)
                .doesNotContain("updateStatus");
    }

    private List<String> tableNames() {
        return jdbcTemplate.queryForList(
                """
                select table_name
                from information_schema.tables
                where table_schema = database()
                """,
                String.class);
    }

    private List<String> columnNames(String tableName) {
        return jdbcTemplate.queryForList(
                """
                select column_name
                from information_schema.columns
                where table_schema = database()
                  and table_name = ?
                order by ordinal_position
                """,
                String.class,
                tableName);
    }

    private int foreignKeyCount(String tableName) {
        Integer count = jdbcTemplate.queryForObject(
                """
                select count(*)
                from information_schema.table_constraints
                where table_schema = database()
                  and table_name = ?
                  and constraint_type = 'FOREIGN KEY'
                """,
                Integer.class,
                tableName);
        return count == null ? 0 : count;
    }

    private void insertRunWithStatus(String id, String clusterId, String taskId, String status) {
        jdbcTemplate.update(
                """
                insert into diagnosis_runs (
                    id, cluster_id, task_id, status, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?)
                """,
                id,
                clusterId,
                taskId,
                status,
                at(0),
                at(0));
    }

    private void insertRunWithVerdict(String id, String clusterId, String taskId, String verdict) {
        jdbcTemplate.update(
                """
                insert into diagnosis_runs (
                    id, cluster_id, task_id, status, verdict, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?)
                """,
                id,
                clusterId,
                taskId,
                "SUCCEEDED",
                verdict,
                at(0),
                at(0));
    }

    private void insertItemWithLayer(String diagnosisId, String layer) {
        insertItem("item-invalid-layer-" + suffix(), diagnosisId, layer, "PASS", "KUBERNETES");
    }

    private void insertItemWithStatus(String diagnosisId, String status) {
        insertItem("item-invalid-status-" + suffix(), diagnosisId, "KUBERNETES", status, "KUBERNETES");
    }

    private void insertItemWithSource(String diagnosisId, String source) {
        insertItem("item-invalid-source-" + suffix(), diagnosisId, "KUBERNETES", "PASS", source);
    }

    private void insertItem(String id, String diagnosisId, String layer, String status, String source) {
        jdbcTemplate.update(
                """
                insert into diagnosis_items (
                    id, diagnosis_id, seq, layer, check_key, status, source, created_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                id,
                diagnosisId,
                1,
                layer,
                "K8S_UNITSET_READY",
                status,
                source,
                at(0));
    }

    private Cluster cluster(String id, ClusterLifecyclePhase phase) {
        return new Cluster(
                id,
                "ch-" + suffix(),
                "analytics",
                "26.3.9.8",
                2,
                3,
                "2",
                "4Gi",
                "100Gi",
                null,
                true,
                phase,
                at(0),
                at(0),
                null);
    }

    private OperationTask task(String id, String clusterId, OperationTaskStatus status) {
        return task(id, clusterId, status, at(0));
    }

    private OperationTask task(String id, String clusterId, OperationTaskStatus status, LocalDateTime createdAt) {
        return new OperationTask(
                id,
                clusterId,
                OperationTaskType.HEALTH_DIAGNOSIS,
                status,
                null,
                JSON.objectNode().put("diagnosisId", "diag-" + id).put("clusterId", clusterId),
                createdAt.plusMinutes(30),
                status == OperationTaskStatus.PENDING ? null : createdAt.plusSeconds(1),
                status == OperationTaskStatus.PENDING || status == OperationTaskStatus.RUNNING ? null : createdAt.plusSeconds(2),
                createdAt);
    }

    private DiagnosisRun run(String id, String clusterId, String taskId, DiagnosisRunStatus status) {
        return run(id, clusterId, taskId, status, null, null, at(0));
    }

    private DiagnosisRun run(
            String id,
            String clusterId,
            String taskId,
            DiagnosisRunStatus status,
            JsonNode summaryJson) {
        return run(id, clusterId, taskId, status, null, summaryJson, at(0));
    }

    private DiagnosisRun run(
            String id,
            String clusterId,
            String taskId,
            DiagnosisRunStatus status,
            DiagnosisVerdict verdict,
            JsonNode summaryJson,
            LocalDateTime createdAt) {
        return new DiagnosisRun(
                id,
                clusterId,
                taskId,
                status,
                verdict,
                summaryJson,
                status == DiagnosisRunStatus.PENDING ? null : createdAt.plusSeconds(1),
                status == DiagnosisRunStatus.PENDING || status == DiagnosisRunStatus.RUNNING ? null : createdAt.plusSeconds(2),
                createdAt,
                createdAt);
    }

    private DiagnosisItem item(
            String id,
            String diagnosisId,
            int seq,
            String checkKey,
            DiagnosisItemStatus status) {
        ObjectNode evidence = JSON.objectNode();
        evidence.put("expectedClickHouseUnits", 2);
        evidence.put("readyClickHouseUnits", status == DiagnosisItemStatus.PASS ? 2 : 1);
        return new DiagnosisItem(
                id,
                diagnosisId,
                seq,
                DiagnosisItemLayer.KUBERNETES,
                checkKey,
                status,
                status == DiagnosisItemStatus.WARN ? DiagnosisItemSource.NO_DATA : DiagnosisItemSource.KUBERNETES,
                status == DiagnosisItemStatus.PASS ? null : "EXPECTED_REPLICAS_NOT_READY",
                evidence,
                at(seq));
    }

    private JsonNode counts(int pass, int warn, int fail) {
        ObjectNode node = JSON.objectNode();
        node.put("pass", pass);
        node.put("warn", warn);
        node.put("fail", fail);
        return node;
    }

    private JsonNode sensitiveJson(String value) {
        ObjectNode node = JSON.objectNode();
        node.put("raw", value);
        return node;
    }

    private LocalDateTime at(int seconds) {
        return LocalDateTime.of(2026, 6, 5, 10, 30, seconds);
    }

    private String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
