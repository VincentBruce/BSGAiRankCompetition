package com.bsgai.clickhouseops.controller;

import com.bsgai.clickhouseops.common.response.ApiResponse;
import com.bsgai.clickhouseops.dto.task.TaskDetailResponse;
import com.bsgai.clickhouseops.dto.task.TaskListResponse;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.service.task.TaskReadService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private static final String ALLOWED_TYPES =
            "CREATE|DELETE|HEALTH_DIAGNOSIS|ROLLING_RESTART|SCALE_OUT|CREDENTIAL_RESET";
    private static final String ALLOWED_STATUSES = "PENDING|RUNNING|SUCCEEDED|FAILED|TIMEOUT";

    private final TaskReadService taskReadService;

    public TaskController(TaskReadService taskReadService) {
        this.taskReadService = taskReadService;
    }

    @GetMapping
    public ApiResponse<TaskListResponse> listTasks(
            @RequestParam(required = false) String clusterId,
            @RequestParam(required = false)
                    @Pattern(regexp = ALLOWED_TYPES, message = "type must be one of allowed task types")
                    String type,
            @RequestParam(required = false)
                    @Pattern(regexp = ALLOWED_STATUSES, message = "status must be one of allowed task statuses")
                    String status,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(taskReadService.listTasks(
                clusterId,
                parseType(type),
                parseStatus(status),
                page,
                size));
    }

    @GetMapping("/{taskId}")
    public ApiResponse<TaskDetailResponse> getTask(@PathVariable String taskId) {
        return ApiResponse.success(taskReadService.getTask(taskId));
    }

    private OperationTaskType parseType(String type) {
        return type == null || type.isBlank() ? null : OperationTaskType.valueOf(type);
    }

    private OperationTaskStatus parseStatus(String status) {
        return status == null || status.isBlank() ? null : OperationTaskStatus.valueOf(status);
    }
}
