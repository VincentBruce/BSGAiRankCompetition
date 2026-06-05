package com.bsgai.clickhouseops.service.diagnosis;

import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisDetailItemResponse;
import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisDetailResponse;
import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisItemCountsResponse;
import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisListItemResponse;
import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisListResponse;
import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisReadTime;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItem;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisItemStatus;
import com.bsgai.clickhouseops.model.diagnosis.DiagnosisRun;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisItemRepository;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisRunPage;
import com.bsgai.clickhouseops.repository.diagnosis.DiagnosisRunRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

@Service
public class DiagnosisReadService {

    private final ClusterRepository clusterRepository;
    private final DiagnosisRunRepository runRepository;
    private final DiagnosisItemRepository itemRepository;

    public DiagnosisReadService(
            ClusterRepository clusterRepository,
            DiagnosisRunRepository runRepository,
            DiagnosisItemRepository itemRepository) {
        this.clusterRepository = clusterRepository;
        this.runRepository = runRepository;
        this.itemRepository = itemRepository;
    }

    public DiagnosisListResponse list(String clusterId, int page, int size) {
        clusterRepository.findActiveById(clusterId)
                .orElseThrow(() -> new BusinessException(ApiErrorCode.CLUSTER_NOT_FOUND));
        DiagnosisRunPage runPage = runRepository.findPageByClusterId(clusterId, page, size);
        return new DiagnosisListResponse(
                runPage.items().stream().map(this::toListItem).toList(),
                page,
                size,
                runPage.total());
    }

    public DiagnosisDetailResponse get(String diagnosisId) {
        DiagnosisRun run = runRepository.findById(diagnosisId)
                .orElseThrow(() -> new BusinessException(ApiErrorCode.DIAGNOSIS_NOT_FOUND));
        List<DiagnosisItem> items = itemRepository.findByDiagnosisId(run.id());
        return new DiagnosisDetailResponse(
                run.id(),
                run.clusterId(),
                run.taskId(),
                run.status().name(),
                run.verdict() == null ? null : run.verdict().name(),
                counts(run.summaryJson(), items),
                items.stream().map(this::toDetailItem).toList(),
                DiagnosisReadTime.format(run.startedAt()),
                DiagnosisReadTime.format(run.finishedAt()),
                DiagnosisReadTime.format(run.createdAt()));
    }

    private DiagnosisListItemResponse toListItem(DiagnosisRun run) {
        return new DiagnosisListItemResponse(
                run.id(),
                run.clusterId(),
                run.taskId(),
                run.status().name(),
                run.verdict() == null ? null : run.verdict().name(),
                counts(run.summaryJson(), List.of()),
                DiagnosisReadTime.format(run.startedAt()),
                DiagnosisReadTime.format(run.finishedAt()),
                DiagnosisReadTime.format(run.createdAt()));
    }

    private DiagnosisDetailItemResponse toDetailItem(DiagnosisItem item) {
        return new DiagnosisDetailItemResponse(
                item.seq(),
                item.layer().name(),
                item.checkKey(),
                item.status().name(),
                item.source().name(),
                item.reasonCode(),
                item.evidenceJson());
    }

    private DiagnosisItemCountsResponse counts(JsonNode summaryJson, List<DiagnosisItem> items) {
        if (summaryJson != null) {
            return new DiagnosisItemCountsResponse(
                    longValue(summaryJson, "pass"),
                    longValue(summaryJson, "warn"),
                    longValue(summaryJson, "fail"));
        }
        return new DiagnosisItemCountsResponse(
                count(items, DiagnosisItemStatus.PASS),
                count(items, DiagnosisItemStatus.WARN),
                count(items, DiagnosisItemStatus.FAIL));
    }

    private long longValue(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || !value.canConvertToLong() ? 0 : value.asLong();
    }

    private long count(List<DiagnosisItem> items, DiagnosisItemStatus status) {
        return items.stream().filter(item -> item.status() == status).count();
    }
}
