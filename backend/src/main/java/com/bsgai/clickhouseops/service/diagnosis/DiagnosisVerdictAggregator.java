package com.bsgai.clickhouseops.service.diagnosis;

import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItem;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRunStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisVerdict;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

@Component
public class DiagnosisVerdictAggregator {

    static final List<String> FIXED_CHECK_KEYS = List.of(
            "K8S_UNITSET_READY",
            "K8S_POD_READY",
            "CLICKHOUSE_LOGIN",
            "CLICKHOUSE_REPLICA_STATUS",
            "KEEPER_UNITSET_READY",
            "PROMETHEUS_AVAILABLE");

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    public DiagnosisRunConclusion fromTaskTerminal(OperationTaskStatus taskStatus, List<DiagnosisItem> items) {
        if (taskStatus == OperationTaskStatus.FAILED) {
            return new DiagnosisRunConclusion(DiagnosisRunStatus.FAILED, null, countSummary(items));
        }
        if (taskStatus == OperationTaskStatus.TIMEOUT) {
            return new DiagnosisRunConclusion(DiagnosisRunStatus.TIMEOUT, null, countSummary(items));
        }
        if (taskStatus != OperationTaskStatus.SUCCEEDED) {
            throw new IllegalArgumentException("taskStatus must be terminal");
        }
        if (!hasCompleteFixedItems(items)) {
            ObjectNode summary = countSummary(items);
            summary.put("reason", "DIAGNOSIS_ITEMS_INCOMPLETE");
            return new DiagnosisRunConclusion(DiagnosisRunStatus.FAILED, null, summary);
        }
        return new DiagnosisRunConclusion(DiagnosisRunStatus.SUCCEEDED, verdict(items), countSummary(items));
    }

    public boolean hasCompleteFixedItems(List<DiagnosisItem> items) {
        if (items.size() != FIXED_CHECK_KEYS.size()) {
            return false;
        }
        Set<String> keys = new HashSet<>(items.stream().map(DiagnosisItem::checkKey).toList());
        return keys.containsAll(FIXED_CHECK_KEYS);
    }

    private DiagnosisVerdict verdict(List<DiagnosisItem> items) {
        if (items.stream().anyMatch(item -> item.status() == DiagnosisItemStatus.FAIL)) {
            return DiagnosisVerdict.FAIL;
        }
        if (items.stream().anyMatch(item -> item.status() == DiagnosisItemStatus.WARN)) {
            return DiagnosisVerdict.WARN;
        }
        return DiagnosisVerdict.PASS;
    }

    private ObjectNode countSummary(List<DiagnosisItem> items) {
        ObjectNode summary = JSON.objectNode();
        summary.put("pass", count(items, DiagnosisItemStatus.PASS));
        summary.put("warn", count(items, DiagnosisItemStatus.WARN));
        summary.put("fail", count(items, DiagnosisItemStatus.FAIL));
        return summary;
    }

    private long count(List<DiagnosisItem> items, DiagnosisItemStatus status) {
        return items.stream().filter(item -> item.status() == status).count();
    }
}
