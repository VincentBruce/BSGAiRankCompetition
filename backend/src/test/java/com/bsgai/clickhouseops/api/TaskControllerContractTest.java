package com.bsgai.clickhouseops.api;

import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertEnvelope;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertError;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertTidHeaderMatchesBody;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.responseBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bsgai.clickhouseops.common.tid.TidFilter;
import com.bsgai.clickhouseops.config.api.ApiErrorMessageProperties;
import com.bsgai.clickhouseops.controller.TaskController;
import com.bsgai.clickhouseops.dto.task.TaskDetailResponse;
import com.bsgai.clickhouseops.dto.task.TaskListItemResponse;
import com.bsgai.clickhouseops.dto.task.TaskListResponse;
import com.bsgai.clickhouseops.dto.task.TaskStepResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.exception.GlobalExceptionHandler;
import com.bsgai.clickhouseops.model.task.OperationTaskStatus;
import com.bsgai.clickhouseops.model.task.OperationTaskType;
import com.bsgai.clickhouseops.service.task.TaskReadService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.node.JsonNodeFactory;

@WebMvcTest(controllers = TaskController.class)
@Import({TaskControllerContractTest.FakeServiceConfiguration.class, GlobalExceptionHandler.class, TidFilter.class})
@EnableConfigurationProperties(ApiErrorMessageProperties.class)
class TaskControllerContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FakeTaskReadService taskReadService;

    @Test
    void listTasksReturnsWrappedContractAndNoForbiddenFields() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/tasks")
                        .param("clusterId", "cluster-a")
                        .param("type", "CREATE")
                        .param("status", "RUNNING")
                        .param("page", "1")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertThat(body.get("returnCode")).isEqualTo("0");
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("label")
                .doesNotContain("displayName")
                .doesNotContain("displayText")
                .doesNotContain("params")
                .doesNotContain("password")
                .doesNotContain("secret")
                .doesNotContain("token")
                .doesNotContain("kubeconfig");
        assertThat(taskReadService.lastType).isEqualTo(OperationTaskType.CREATE);
        assertThat(taskReadService.lastStatus).isEqualTo(OperationTaskStatus.RUNNING);
    }

    @Test
    void detailReturnsStepsAndDoesNotReturnInternalStepName() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/tasks/task-a"))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertThat(result.getResponse().getContentAsString())
                .contains("CREATE_KEEPER_UNITSET")
                .contains("\"result\":{\"ready\":true}")
                .doesNotContain("Internal Step Name")
                .doesNotContain("params");
    }

    @Test
    void missingTaskReturnsBusiness404() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/tasks/missing"))
                .andExpect(status().isNotFound())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertError(body, "-404102", "任务不存在");
    }

    @Test
    void invalidQueryParametersReturnExistingGeneric400() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/tasks").param("type", "BROKEN"))
                .andExpect(status().isBadRequest())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertError(body, "-400001", "参数校验错误");
    }

    @Test
    void noTaskWriteEndpointsExistInThisPhase() throws Exception {
        mockMvc.perform(post("/api/tasks")).andExpect(status().isMethodNotAllowed());
        mockMvc.perform(put("/api/tasks/task-a")).andExpect(status().isMethodNotAllowed());
        mockMvc.perform(patch("/api/tasks/task-a")).andExpect(status().isMethodNotAllowed());
        mockMvc.perform(delete("/api/tasks/task-a")).andExpect(status().isMethodNotAllowed());
    }

    @TestConfiguration
    static class FakeServiceConfiguration {
        @Bean
        FakeTaskReadService taskReadService() {
            return new FakeTaskReadService();
        }
    }

    static final class FakeTaskReadService extends TaskReadService {
        private OperationTaskType lastType;
        private OperationTaskStatus lastStatus;

        FakeTaskReadService() {
            super(null, null, null);
        }

        @Override
        public TaskListResponse listTasks(
                String clusterId,
                OperationTaskType type,
                OperationTaskStatus status,
                int page,
                int size) {
            lastType = type;
            lastStatus = status;
            return new TaskListResponse(
                    List.of(new TaskListItemResponse(
                            "task-a",
                            clusterId,
                            "ch-a",
                            "analytics",
                            type.name(),
                            status.name(),
                            null,
                            "2026-06-01 11:00:00",
                            "2026-06-01 10:31:00",
                            null,
                            "2026-06-01 10:30:00")),
                    page,
                    size,
                    1);
        }

        @Override
        public TaskDetailResponse getTask(String taskId) {
            if ("missing".equals(taskId)) {
                throw new BusinessException(ApiErrorCode.TASK_NOT_FOUND);
            }
            return new TaskDetailResponse(
                    taskId,
                    "cluster-a",
                    "ch-a",
                    "analytics",
                    "CREATE",
                    "SUCCEEDED",
                    null,
                    "2026-06-01 11:00:00",
                    "2026-06-01 10:31:00",
                    "2026-06-01 10:32:00",
                    "2026-06-01 10:30:00",
                    List.of(new TaskStepResponse(
                            1,
                            "CREATE_KEEPER_UNITSET",
                            "SUCCEEDED",
                            null,
                            "keeper",
                            JSON.objectNode().put("ready", true),
                            "2026-06-01 10:31:00",
                            "2026-06-01 10:31:30")));
        }
    }
}
