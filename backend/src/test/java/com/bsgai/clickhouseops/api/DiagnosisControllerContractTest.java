package com.bsgai.clickhouseops.api;

import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertEnvelope;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertError;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.assertTidHeaderMatchesBody;
import static com.bsgai.clickhouseops.api.ApiContractAssertions.responseBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bsgai.clickhouseops.common.tid.TidFilter;
import com.bsgai.clickhouseops.config.api.ApiErrorMessageProperties;
import com.bsgai.clickhouseops.controller.DiagnosisController;
import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisDetailItemResponse;
import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisDetailResponse;
import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisItemCountsResponse;
import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisListItemResponse;
import com.bsgai.clickhouseops.dto.diagnosis.DiagnosisListResponse;
import com.bsgai.clickhouseops.dto.diagnosis.SubmitDiagnosisResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.exception.GlobalExceptionHandler;
import com.bsgai.clickhouseops.service.diagnosis.DiagnosisCommandService;
import com.bsgai.clickhouseops.service.diagnosis.DiagnosisReadService;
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

@WebMvcTest(controllers = DiagnosisController.class)
@Import({DiagnosisControllerContractTest.FakeServiceConfiguration.class, GlobalExceptionHandler.class, TidFilter.class})
@EnableConfigurationProperties(ApiErrorMessageProperties.class)
class DiagnosisControllerContractTest {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FakeDiagnosisCommandService commandService;

    @Autowired
    private FakeDiagnosisReadService readService;

    @Test
    void submitDiagnosisReturnsPendingTaskEnvelopeWithoutExternalOrSensitiveFields() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/clusters/cluster-a/diagnoses"))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertThat(body.get("returnCode")).isEqualTo("0");
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) body.get("returnMessage");
        assertThat(payload)
                .containsEntry("diagnosisId", "diag-a")
                .containsEntry("taskId", "task-a")
                .containsEntry("status", "PENDING");
        assertThat(commandService.lastSubmittedClusterId).isEqualTo("cluster-a");
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("label")
                .doesNotContain("displayName")
                .doesNotContain("displayText")
                .doesNotContain("password")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT ")
                .doesNotContain("raw external");
    }

    @Test
    void listDiagnosesReturnsPagedRunsWithoutItemDetailsOrTaskParams() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/clusters/cluster-a/diagnoses")
                        .param("page", "1")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) body.get("returnMessage");
        assertThat(payload).containsEntry("page", 1).containsEntry("size", 20).containsEntry("total", 1);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) payload.get("items");
        assertThat(items.getFirst())
                .containsEntry("id", "diag-a")
                .containsEntry("status", "SUCCEEDED")
                .containsEntry("verdict", "WARN");
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("checkKey")
                .doesNotContain("params")
                .doesNotContain("password")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT ");
    }

    @Test
    void detailDiagnosisReturnsStableMachineCodesAndSanitizedEvidenceOnly() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/diagnoses/diag-a"))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) body.get("returnMessage");
        assertThat(payload)
                .containsEntry("id", "diag-a")
                .containsEntry("status", "SUCCEEDED")
                .containsEntry("verdict", "WARN");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) payload.get("items");
        assertThat(items.getFirst())
                .containsEntry("seq", 1)
                .containsEntry("layer", "KUBERNETES")
                .containsEntry("checkKey", "K8S_UNITSET_READY")
                .containsEntry("status", "PASS")
                .containsEntry("source", "KUBERNETES");
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("label")
                .doesNotContain("displayName")
                .doesNotContain("displayText")
                .doesNotContain("password")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("SELECT ")
                .doesNotContain("raw external");
    }

    @Test
    void businessErrorsUseConfirmedDiagnosisCodes() throws Exception {
        MvcResult missingCluster = mockMvc.perform(post("/api/clusters/missing/diagnoses"))
                .andExpect(status().isNotFound())
                .andReturn();
        assertError(responseBody(missingCluster), "-404101", "集群不存在");

        MvcResult stateConflict = mockMvc.perform(post("/api/clusters/not-running/diagnoses"))
                .andExpect(status().isConflict())
                .andReturn();
        assertError(responseBody(stateConflict), "-409106", "当前集群状态不允许诊断");

        MvcResult activeTaskConflict = mockMvc.perform(post("/api/clusters/active-task/diagnoses"))
                .andExpect(status().isConflict())
                .andReturn();
        assertError(responseBody(activeTaskConflict), "-409101", "集群已有任务执行中");

        MvcResult missingDiagnosis = mockMvc.perform(get("/api/diagnoses/missing"))
                .andExpect(status().isNotFound())
                .andReturn();
        assertError(responseBody(missingDiagnosis), "-404105", "诊断记录不存在");
    }

    @Test
    void invalidPaginationUsesExistingValidationContract() throws Exception {
        MvcResult pageZero = mockMvc.perform(get("/api/clusters/cluster-a/diagnoses").param("page", "0"))
                .andExpect(status().isBadRequest())
                .andReturn();

        assertError(responseBody(pageZero), "-400001", "参数校验错误");
    }

    @TestConfiguration
    static class FakeServiceConfiguration {
        @Bean
        FakeDiagnosisCommandService diagnosisCommandService() {
            return new FakeDiagnosisCommandService();
        }

        @Bean
        FakeDiagnosisReadService diagnosisReadService() {
            return new FakeDiagnosisReadService();
        }
    }

    static final class FakeDiagnosisCommandService extends DiagnosisCommandService {
        private String lastSubmittedClusterId;

        FakeDiagnosisCommandService() {
            super(null, null, null, null);
        }

        @Override
        public SubmitDiagnosisResponse submit(String clusterId) {
            lastSubmittedClusterId = clusterId;
            return switch (clusterId) {
                case "missing" -> throw new BusinessException(ApiErrorCode.CLUSTER_NOT_FOUND);
                case "not-running" -> throw new BusinessException(ApiErrorCode.CLUSTER_DIAGNOSIS_STATE_CONFLICT);
                case "active-task" -> throw new BusinessException(ApiErrorCode.ACTIVE_TASK_CONFLICT);
                default -> new SubmitDiagnosisResponse("diag-a", "task-a", "PENDING");
            };
        }
    }

    static final class FakeDiagnosisReadService extends DiagnosisReadService {
        FakeDiagnosisReadService() {
            super(null, null, null);
        }

        @Override
        public DiagnosisListResponse list(String clusterId, int page, int size) {
            return new DiagnosisListResponse(
                    List.of(new DiagnosisListItemResponse(
                            "diag-a",
                            clusterId,
                            "task-a",
                            "SUCCEEDED",
                            "WARN",
                            new DiagnosisItemCountsResponse(4, 1, 0),
                            "2026-06-05 10:30:00",
                            "2026-06-05 10:30:03",
                            "2026-06-05 10:29:59")),
                    page,
                    size,
                    1);
        }

        @Override
        public DiagnosisDetailResponse get(String diagnosisId) {
            if ("missing".equals(diagnosisId)) {
                throw new BusinessException(ApiErrorCode.DIAGNOSIS_NOT_FOUND);
            }
            return new DiagnosisDetailResponse(
                    "diag-a",
                    "cluster-a",
                    "task-a",
                    "SUCCEEDED",
                    "WARN",
                    new DiagnosisItemCountsResponse(4, 1, 0),
                    List.of(new DiagnosisDetailItemResponse(
                            1,
                            "KUBERNETES",
                            "K8S_UNITSET_READY",
                            "PASS",
                            "KUBERNETES",
                            null,
                            JSON.objectNode()
                                    .put("expectedClickHouseUnits", 2)
                                    .put("readyClickHouseUnits", 2))),
                    "2026-06-05 10:30:00",
                    "2026-06-05 10:30:03",
                    "2026-06-05 10:29:59");
        }
    }
}
