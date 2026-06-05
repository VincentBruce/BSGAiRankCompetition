package com.bsgai.clickhouseops.service.diagnosis;

import static org.assertj.core.api.Assertions.assertThat;

import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItem;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemLayer;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemSource;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRunStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisVerdict;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.node.JsonNodeFactory;

class DiagnosisVerdictAggregatorContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final List<String> CHECK_KEYS = List.of(
            "K8S_UNITSET_READY",
            "K8S_POD_READY",
            "CLICKHOUSE_LOGIN",
            "CLICKHOUSE_REPLICA_STATUS",
            "KEEPER_UNITSET_READY",
            "PROMETHEUS_AVAILABLE");

    private final DiagnosisVerdictAggregator aggregator = new DiagnosisVerdictAggregator();

    @ParameterizedTest
    @MethodSource("terminalStatusAndItemStatusCombinations")
    void aggregationIsExhaustiveForFixedCheckItemsAndTaskTerminalStatuses(
            OperationTaskStatus taskStatus,
            List<DiagnosisItemStatus> itemStatuses) {
        DiagnosisRunConclusion conclusion = aggregator.fromTaskTerminal(taskStatus, items(itemStatuses));

        if (taskStatus == OperationTaskStatus.FAILED) {
            assertThat(conclusion.status()).isEqualTo(DiagnosisRunStatus.FAILED);
            assertThat(conclusion.verdict()).isNull();
            return;
        }
        if (taskStatus == OperationTaskStatus.TIMEOUT) {
            assertThat(conclusion.status()).isEqualTo(DiagnosisRunStatus.TIMEOUT);
            assertThat(conclusion.verdict()).isNull();
            return;
        }

        assertThat(conclusion.status()).isEqualTo(DiagnosisRunStatus.SUCCEEDED);
        assertThat(conclusion.verdict()).isEqualTo(expectedVerdict(itemStatuses));
        assertThat(conclusion.summaryJson().get("pass").asInt())
                .isEqualTo(count(itemStatuses, DiagnosisItemStatus.PASS));
        assertThat(conclusion.summaryJson().get("warn").asInt())
                .isEqualTo(count(itemStatuses, DiagnosisItemStatus.WARN));
        assertThat(conclusion.summaryJson().get("fail").asInt())
                .isEqualTo(count(itemStatuses, DiagnosisItemStatus.FAIL));
    }

    @ParameterizedTest
    @MethodSource("incompleteSucceededItems")
    void succeededTaskWithIncompleteFixedItemsBecomesFailedReconciliation(List<DiagnosisItem> items) {
        DiagnosisRunConclusion conclusion = aggregator.fromTaskTerminal(OperationTaskStatus.SUCCEEDED, items);

        assertThat(conclusion.status()).isEqualTo(DiagnosisRunStatus.FAILED);
        assertThat(conclusion.verdict()).isNull();
        assertThat(conclusion.summaryJson().get("reason").asText())
                .isEqualTo("DIAGNOSIS_ITEMS_INCOMPLETE");
    }

    static Stream<Arguments> terminalStatusAndItemStatusCombinations() {
        List<List<DiagnosisItemStatus>> combinations = new ArrayList<>();
        collectStatusCombinations(new ArrayList<>(), combinations);
        return Stream.of(
                        OperationTaskStatus.SUCCEEDED,
                        OperationTaskStatus.FAILED,
                        OperationTaskStatus.TIMEOUT)
                .flatMap(taskStatus -> combinations.stream()
                        .map(statuses -> Arguments.of(taskStatus, statuses)));
    }

    static Stream<Arguments> incompleteSucceededItems() {
        return Stream.of(
                Arguments.of(List.of()),
                Arguments.of(items(List.of(
                        DiagnosisItemStatus.PASS,
                        DiagnosisItemStatus.PASS,
                        DiagnosisItemStatus.PASS,
                        DiagnosisItemStatus.PASS,
                        DiagnosisItemStatus.PASS))));
    }

    private static void collectStatusCombinations(
            List<DiagnosisItemStatus> prefix,
            List<List<DiagnosisItemStatus>> combinations) {
        if (prefix.size() == CHECK_KEYS.size()) {
            combinations.add(List.copyOf(prefix));
            return;
        }
        for (DiagnosisItemStatus status : DiagnosisItemStatus.values()) {
            prefix.add(status);
            collectStatusCombinations(prefix, combinations);
            prefix.removeLast();
        }
    }

    private static DiagnosisVerdict expectedVerdict(List<DiagnosisItemStatus> statuses) {
        if (statuses.contains(DiagnosisItemStatus.FAIL)) {
            return DiagnosisVerdict.FAIL;
        }
        if (statuses.contains(DiagnosisItemStatus.WARN)) {
            return DiagnosisVerdict.WARN;
        }
        return DiagnosisVerdict.PASS;
    }

    private static long count(List<DiagnosisItemStatus> statuses, DiagnosisItemStatus expected) {
        return statuses.stream().filter(status -> status == expected).count();
    }

    private static List<DiagnosisItem> items(List<DiagnosisItemStatus> statuses) {
        List<DiagnosisItem> items = new ArrayList<>();
        for (int index = 0; index < statuses.size(); index++) {
            items.add(new DiagnosisItem(
                    "item-" + index,
                    "diag-a",
                    index + 1,
                    layer(index),
                    CHECK_KEYS.get(index),
                    statuses.get(index),
                    source(index),
                    statuses.get(index) == DiagnosisItemStatus.PASS ? null : "CHECK_NOT_PASS",
                    JSON.objectNode().put("seq", index + 1),
                    LocalDateTime.of(2026, 6, 5, 10, 30, index)));
        }
        return items;
    }

    private static DiagnosisItemLayer layer(int index) {
        return switch (index) {
            case 0, 1 -> DiagnosisItemLayer.KUBERNETES;
            case 2, 3 -> DiagnosisItemLayer.CLICKHOUSE;
            case 4 -> DiagnosisItemLayer.KEEPER;
            case 5 -> DiagnosisItemLayer.PROMETHEUS;
            default -> throw new IllegalArgumentException("unexpected check index");
        };
    }

    private static DiagnosisItemSource source(int index) {
        return switch (index) {
            case 0, 1, 4 -> DiagnosisItemSource.KUBERNETES;
            case 2 -> DiagnosisItemSource.CLICKHOUSE_SQL;
            case 3 -> DiagnosisItemSource.CLICKHOUSE_SYSTEM_TABLE;
            case 5 -> DiagnosisItemSource.PROMETHEUS;
            default -> throw new IllegalArgumentException("unexpected check index");
        };
    }
}
