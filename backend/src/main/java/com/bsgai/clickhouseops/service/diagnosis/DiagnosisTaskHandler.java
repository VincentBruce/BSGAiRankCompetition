package com.bsgai.clickhouseops.service.diagnosis;

import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItem;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemLayer;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemSource;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRunStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisItemRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisRunRepository;
import com.bsgai.clickhouseops.task.TaskDeadlineExceededException;
import com.bsgai.clickhouseops.task.TaskExecutionContext;
import com.bsgai.clickhouseops.task.TaskHandler;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Component
public class DiagnosisTaskHandler implements TaskHandler {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final String DIAGNOSIS_STEP_FAILED = "DIAGNOSIS_STEP_FAILED";

    private final DiagnosisRunRepository runRepository;
    private final DiagnosisItemRepository itemRepository;
    private final ClusterHealthChecker healthChecker;
    private final DiagnosisVerdictAggregator verdictAggregator;
    private final Clock clock;

    public DiagnosisTaskHandler(
            DiagnosisRunRepository runRepository,
            DiagnosisItemRepository itemRepository,
            ClusterHealthChecker healthChecker,
            DiagnosisVerdictAggregator verdictAggregator,
            Clock clock) {
        this.runRepository = runRepository;
        this.itemRepository = itemRepository;
        this.healthChecker = healthChecker;
        this.verdictAggregator = verdictAggregator;
        this.clock = clock;
    }

    @Override
    public OperationTaskType taskType() {
        return OperationTaskType.HEALTH_DIAGNOSIS;
    }

    @Override
    public void execute(TaskExecutionContext context) {
        Params params = params(context.task().params());
        AtomicReference<List<HealthCheckResult>> checks = new AtomicReference<>(List.of());
        try {
            runStep(context, "MARK_DIAGNOSIS_RUNNING", () -> {
                runRepository.markRunning(params.diagnosisId(), now());
                return JSON.objectNode().put("status", DiagnosisRunStatus.RUNNING.name());
            });
            runStep(context, "CHECK_KUBERNETES", () -> {
                checks.set(healthChecker.check(checkRequest(params)));
                return persistItems(params.diagnosisId(), checksByKeys(
                        checks.get(),
                        List.of("K8S_UNITSET_READY", "K8S_POD_READY", "KEEPER_UNITSET_READY")));
            });
            runStep(context, "CHECK_CLICKHOUSE", () -> persistItems(params.diagnosisId(), checksByKeys(
                    checks.get(),
                    List.of("CLICKHOUSE_LOGIN", "CLICKHOUSE_REPLICA_STATUS"))));
            runStep(context, "CHECK_PROMETHEUS", () -> persistItems(params.diagnosisId(), checksByKeys(
                    checks.get(),
                    List.of("PROMETHEUS_AVAILABLE"))));
            runStep(context, "FINALIZE_DIAGNOSIS", () -> finalizeDiagnosis(params.diagnosisId()));
        } catch (TaskDeadlineExceededException exception) {
            markTerminalFromActive(params.diagnosisId(), DiagnosisRunStatus.TIMEOUT, null, timeoutSummary());
            throw exception;
        } catch (RuntimeException exception) {
            markTerminalFromActive(params.diagnosisId(), DiagnosisRunStatus.FAILED, null, failureSummary());
            throw exception;
        }
    }

    private HealthCheckRequest checkRequest(Params params) {
        return new HealthCheckRequest(
                params.clusterId(),
                params.clusterName(),
                params.namespace(),
                params.clickHouseReplicas(),
                params.keeperReplicas());
    }

    private List<HealthCheckResult> checksByKeys(List<HealthCheckResult> checks, List<String> keys) {
        return keys.stream()
                .map(key -> checks.stream()
                        .filter(check -> key.equals(check.checkKey()))
                        .findFirst()
                        .orElseThrow())
                .toList();
    }

    private JsonNode persistItems(String diagnosisId, List<HealthCheckResult> checks) {
        List<DiagnosisItem> items = checks.stream()
                .map(check -> item(diagnosisId, check))
                .sorted(Comparator.comparingInt(DiagnosisItem::seq))
                .toList();
        itemRepository.insertAll(items);
        return stepResult(items);
    }

    private JsonNode finalizeDiagnosis(String diagnosisId) {
        List<DiagnosisItem> items = itemRepository.findByDiagnosisId(diagnosisId);
        DiagnosisRunConclusion conclusion = verdictAggregator.fromTaskTerminal(OperationTaskStatus.SUCCEEDED, items);
        markTerminalFromActive(diagnosisId, conclusion.status(), conclusion.verdict(), conclusion.summaryJson());
        return conclusion.summaryJson();
    }

    private DiagnosisItem item(String diagnosisId, HealthCheckResult check) {
        return new DiagnosisItem(
                newId(),
                diagnosisId,
                seq(check.checkKey()),
                layer(check.checkKey()),
                check.checkKey(),
                status(check.status()),
                source(check.source()),
                check.reasonCode(),
                check.evidence(),
                now());
    }

    private int seq(String checkKey) {
        return switch (checkKey) {
            case "K8S_UNITSET_READY" -> 1;
            case "K8S_POD_READY" -> 2;
            case "CLICKHOUSE_LOGIN" -> 3;
            case "CLICKHOUSE_REPLICA_STATUS" -> 4;
            case "KEEPER_UNITSET_READY" -> 5;
            case "PROMETHEUS_AVAILABLE" -> 6;
            default -> throw new IllegalArgumentException("Unknown checkKey: " + checkKey);
        };
    }

    private DiagnosisItemLayer layer(String checkKey) {
        return switch (checkKey) {
            case "K8S_UNITSET_READY", "K8S_POD_READY" -> DiagnosisItemLayer.KUBERNETES;
            case "CLICKHOUSE_LOGIN", "CLICKHOUSE_REPLICA_STATUS" -> DiagnosisItemLayer.CLICKHOUSE;
            case "KEEPER_UNITSET_READY" -> DiagnosisItemLayer.KEEPER;
            case "PROMETHEUS_AVAILABLE" -> DiagnosisItemLayer.PROMETHEUS;
            default -> throw new IllegalArgumentException("Unknown checkKey: " + checkKey);
        };
    }

    private DiagnosisItemStatus status(HealthCheckStatus status) {
        return switch (status) {
            case PASS -> DiagnosisItemStatus.PASS;
            case WARN -> DiagnosisItemStatus.WARN;
            case FAIL -> DiagnosisItemStatus.FAIL;
        };
    }

    private DiagnosisItemSource source(HealthCheckSource source) {
        return switch (source) {
            case KUBERNETES -> DiagnosisItemSource.KUBERNETES;
            case CLICKHOUSE_SQL -> DiagnosisItemSource.CLICKHOUSE_SQL;
            case CLICKHOUSE_SYSTEM_TABLE -> DiagnosisItemSource.CLICKHOUSE_SYSTEM_TABLE;
            case PROMETHEUS -> DiagnosisItemSource.PROMETHEUS;
            case COLLECTION_FAILED -> DiagnosisItemSource.COLLECTION_FAILED;
            case NO_DATA -> DiagnosisItemSource.NO_DATA;
        };
    }

    private JsonNode stepResult(List<DiagnosisItem> items) {
        ObjectNode result = JSON.objectNode();
        result.put("pass", count(items, DiagnosisItemStatus.PASS));
        result.put("warn", count(items, DiagnosisItemStatus.WARN));
        result.put("fail", count(items, DiagnosisItemStatus.FAIL));
        var checkKeys = result.putArray("checkKeys");
        items.stream().map(DiagnosisItem::checkKey).forEach(checkKeys::add);
        return result;
    }

    private long count(List<DiagnosisItem> items, DiagnosisItemStatus status) {
        return items.stream().filter(item -> item.status() == status).count();
    }

    private void markTerminalFromActive(
            String diagnosisId,
            DiagnosisRunStatus targetStatus,
            com.bsgai.clickhouseops.model.diagnosis.DiagnosisVerdict verdict,
            JsonNode summaryJson) {
        if (runRepository.markTerminal(diagnosisId, DiagnosisRunStatus.RUNNING, targetStatus, verdict, summaryJson, now())) {
            return;
        }
        runRepository.markTerminal(diagnosisId, DiagnosisRunStatus.PENDING, targetStatus, verdict, summaryJson, now());
    }

    private ObjectNode failureSummary() {
        return JSON.objectNode().put("reason", "DIAGNOSIS_HANDLER_FAILED");
    }

    private ObjectNode timeoutSummary() {
        return JSON.objectNode().put("reason", "DIAGNOSIS_TASK_TIMEOUT");
    }

    private JsonNode runStep(TaskExecutionContext context, String stepCode, StepAction action) {
        context.startStep(stepCode);
        try {
            JsonNode result = action.run();
            context.succeedStep(stepCode, result);
            return result;
        } catch (RuntimeException exception) {
            try {
                context.failStepAfterDeadline(stepCode, DIAGNOSIS_STEP_FAILED);
            } catch (RuntimeException ignored) {
                // Runtime finalization owns the task if state or deadline raced this failure update.
            }
            throw exception;
        }
    }

    private Params params(JsonNode params) {
        return new Params(
                text(params, "diagnosisId"),
                text(params, "clusterId"),
                text(params, "clusterName"),
                text(params, "namespace"),
                integer(params, "clickHouseReplicas"),
                integer(params, "keeperReplicas"));
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing task param: " + field);
        }
        return value.asText();
    }

    private int integer(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null) {
            throw new IllegalArgumentException("Missing task param: " + field);
        }
        return value.asInt();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private String newId() {
        return UUID.randomUUID().toString();
    }

    private record Params(
            String diagnosisId,
            String clusterId,
            String clusterName,
            String namespace,
            int clickHouseReplicas,
            int keeperReplicas) {
    }

    @FunctionalInterface
    private interface StepAction {
        JsonNode run();
    }
}
