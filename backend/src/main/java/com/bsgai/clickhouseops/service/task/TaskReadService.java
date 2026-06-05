package com.bsgai.clickhouseops.service.task;

import com.bsgai.clickhouseops.dto.task.TaskDetailResponse;
import com.bsgai.clickhouseops.dto.task.TaskListItemResponse;
import com.bsgai.clickhouseops.dto.task.TaskListResponse;
import com.bsgai.clickhouseops.dto.task.TaskReadTime;
import com.bsgai.clickhouseops.dto.task.TaskStepResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.model.cluster.Cluster;
import com.bsgai.clickhouseops.model.task.OperationTask;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskStep;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.repository.cluster.ClusterRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskPage;
import com.bsgai.clickhouseops.repository.task.OperationTaskRepository;
import com.bsgai.clickhouseops.repository.task.OperationTaskStepRepository;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class TaskReadService {

    private final OperationTaskRepository taskRepository;
    private final OperationTaskStepRepository stepRepository;
    private final ClusterRepository clusterRepository;

    public TaskReadService(
            OperationTaskRepository taskRepository,
            OperationTaskStepRepository stepRepository,
            ClusterRepository clusterRepository) {
        this.taskRepository = taskRepository;
        this.stepRepository = stepRepository;
        this.clusterRepository = clusterRepository;
    }

    public TaskListResponse listTasks(
            String clusterId,
            OperationTaskType type,
            OperationTaskStatus status,
            int page,
            int size) {
        OperationTaskPage taskPage = taskRepository.findPage(clusterId, type, status, page, size);
        Map<String, Cluster> clusters = clusterRepository.findByIds(
                taskPage.items().stream().map(OperationTask::clusterId).distinct().toList());
        List<TaskListItemResponse> items = taskPage.items().stream()
                .map(task -> toListItem(task, clusters.get(task.clusterId())))
                .toList();
        return new TaskListResponse(items, page, size, taskPage.total());
    }

    public TaskDetailResponse getTask(String taskId) {
        OperationTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(ApiErrorCode.TASK_NOT_FOUND));
        Cluster cluster = clusterRepository.findById(task.clusterId()).orElse(null);
        return toDetail(task, cluster, stepRepository.findByTaskId(taskId));
    }

    private TaskListItemResponse toListItem(OperationTask task, Cluster cluster) {
        return new TaskListItemResponse(
                task.id(),
                task.clusterId(),
                cluster == null ? null : cluster.name(),
                cluster == null ? null : cluster.namespace(),
                task.type().name(),
                task.status().name(),
                task.failureReason(),
                TaskReadTime.format(task.deadline()),
                TaskReadTime.format(task.startedAt()),
                TaskReadTime.format(task.finishedAt()),
                TaskReadTime.format(task.createdAt()));
    }

    private TaskDetailResponse toDetail(OperationTask task, Cluster cluster, List<OperationTaskStep> steps) {
        return new TaskDetailResponse(
                task.id(),
                task.clusterId(),
                cluster == null ? null : cluster.name(),
                cluster == null ? null : cluster.namespace(),
                task.type().name(),
                task.status().name(),
                task.failureReason(),
                TaskReadTime.format(task.deadline()),
                TaskReadTime.format(task.startedAt()),
                TaskReadTime.format(task.finishedAt()),
                TaskReadTime.format(task.createdAt()),
                steps.stream().map(this::toStep).toList());
    }

    private TaskStepResponse toStep(OperationTaskStep step) {
        return new TaskStepResponse(
                step.seq(),
                step.stepCode(),
                step.status().name(),
                step.failureReason(),
                step.target(),
                step.resultJson(),
                TaskReadTime.format(step.startedAt()),
                TaskReadTime.format(step.finishedAt()));
    }
}
