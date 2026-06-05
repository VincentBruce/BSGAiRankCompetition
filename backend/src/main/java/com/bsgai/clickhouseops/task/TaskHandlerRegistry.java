package com.bsgai.clickhouseops.task;

import com.bsgai.clickhouseops.model.task.OperationTaskType;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class TaskHandlerRegistry {

    private final Map<OperationTaskType, TaskHandler> handlers = new EnumMap<>(OperationTaskType.class);

    public TaskHandlerRegistry(List<TaskHandler> handlers) {
        for (TaskHandler handler : handlers) {
            TaskHandler existing = this.handlers.putIfAbsent(handler.taskType(), handler);
            if (existing != null) {
                throw new IllegalStateException("Duplicate task handler for " + handler.taskType());
            }
        }
    }

    public boolean supports(OperationTaskType type) {
        return handlers.containsKey(type);
    }

    public Optional<TaskHandler> find(OperationTaskType type) {
        return Optional.ofNullable(handlers.get(type));
    }
}
