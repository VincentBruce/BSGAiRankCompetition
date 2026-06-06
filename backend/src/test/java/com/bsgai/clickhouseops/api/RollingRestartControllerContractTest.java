package com.bsgai.clickhouseops.api;

import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertEnvelope;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertError;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertTidHeaderMatchesBody;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.responseBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bsgai.clickhouseops.common.tid.TidFilter;
import com.bsgai.clickhouseops.config.api.ApiErrorMessageProperties;
import com.bsgai.clickhouseops.controller.RollingRestartController;
import com.bsgai.clickhouseops.dto.cluster.restart.RollingRestartResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.exception.GlobalExceptionHandler;
import com.bsgai.clickhouseops.service.cluster.restart.RollingRestartCommandService;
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

@WebMvcTest(controllers = RollingRestartController.class)
@Import({RollingRestartControllerContractTest.FakeServiceConfiguration.class, GlobalExceptionHandler.class, TidFilter.class})
@EnableConfigurationProperties(ApiErrorMessageProperties.class)
class RollingRestartControllerContractTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FakeRollingRestartCommandService commandService;

    @Test
    void submitRollingRestartReturnsWrappedTaskAndIgnoresRequestBody() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/clusters/cluster-a/rolling-restarts")
                        .contentType("application/json")
                        .content("""
                                {
                                  "podName": "must-be-ignored",
                                  "password": "must-not-be-read"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertThat(body.get("returnCode")).isEqualTo("0");
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) body.get("returnMessage");
        assertThat(payload)
                .containsEntry("clusterId", "cluster-a")
                .containsEntry("taskId", "task-rolling")
                .containsEntry("type", "ROLLING_RESTART")
                .containsEntry("taskStatus", "PENDING")
                .containsEntry("unitCount", 2);
        assertThat(commandService.lastClusterId).isEqualTo("cluster-a");
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("must-be-ignored")
                .doesNotContain("must-not-be-read")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT ")
                .doesNotContain("stack")
                .doesNotContain("token")
                .doesNotContain("kubeconfig");
    }

    @Test
    void rollingRestartBusinessErrorsUseConfirmedCodes() throws Exception {
        MvcResult missing = mockMvc.perform(post("/api/clusters/missing/rolling-restarts"))
                .andExpect(status().isNotFound())
                .andReturn();
        assertError(responseBody(missing), "-404101", "集群不存在");

        MvcResult stateConflict = mockMvc.perform(post("/api/clusters/not-running/rolling-restarts"))
                .andExpect(status().isConflict())
                .andReturn();
        assertError(responseBody(stateConflict), "-409107", "当前集群状态不允许滚动重启");

        MvcResult activeTaskConflict = mockMvc.perform(post("/api/clusters/active-task/rolling-restarts"))
                .andExpect(status().isConflict())
                .andReturn();
        assertError(responseBody(activeTaskConflict), "-409101", "集群已有任务执行中");
    }

    @TestConfiguration
    static class FakeServiceConfiguration {
        @Bean
        FakeRollingRestartCommandService rollingRestartCommandService() {
            return new FakeRollingRestartCommandService();
        }
    }

    static final class FakeRollingRestartCommandService extends RollingRestartCommandService {
        private String lastClusterId;

        FakeRollingRestartCommandService() {
            super(null, null, null);
        }

        @Override
        public RollingRestartResponse submit(String clusterId) {
            lastClusterId = clusterId;
            return switch (clusterId) {
                case "missing" -> throw new BusinessException(ApiErrorCode.CLUSTER_NOT_FOUND);
                case "not-running" -> throw new BusinessException(ApiErrorCode.CLUSTER_ROLLING_RESTART_STATE_CONFLICT);
                case "active-task" -> throw new BusinessException(ApiErrorCode.ACTIVE_TASK_CONFLICT);
                default -> new RollingRestartResponse(
                        clusterId,
                        "task-rolling",
                        "ROLLING_RESTART",
                        "PENDING",
                        2);
            };
        }
    }
}
