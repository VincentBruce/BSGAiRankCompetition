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
import com.bsgai.clickhouseops.controller.ClusterController;
import com.bsgai.clickhouseops.dto.cluster.ClusterDetailResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterEventsResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterListItemResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterListResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterMonitoringResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterReadinessResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterResourcesResponse;
import com.bsgai.clickhouseops.dto.cluster.ClusterSpecResponse;
import com.bsgai.clickhouseops.dto.cluster.EventSnapshotResponse;
import com.bsgai.clickhouseops.dto.cluster.LastOperationResponse;
import com.bsgai.clickhouseops.dto.cluster.ReadinessReasonCode;
import com.bsgai.clickhouseops.dto.cluster.ReadinessStatus;
import com.bsgai.clickhouseops.dto.cluster.ServicePortResponse;
import com.bsgai.clickhouseops.dto.cluster.ServiceResourceResponse;
import com.bsgai.clickhouseops.dto.cluster.create.ClusterCreateResponse;
import com.bsgai.clickhouseops.dto.cluster.create.CreateClusterRequest;
import com.bsgai.clickhouseops.dto.cluster.delete.ClusterDeleteResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.exception.GlobalExceptionHandler;
import com.bsgai.clickhouseops.model.cluster.ClusterLifecyclePhase;
import com.bsgai.clickhouseops.service.cluster.ClusterReadService;
import com.bsgai.clickhouseops.service.cluster.create.ClusterCreateCommandService;
import com.bsgai.clickhouseops.service.cluster.delete.ClusterDeleteCommandService;
import java.time.LocalDateTime;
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

@WebMvcTest(controllers = ClusterController.class)
@Import({ClusterControllerContractTest.FakeServiceConfiguration.class, GlobalExceptionHandler.class, TidFilter.class})
@EnableConfigurationProperties(ApiErrorMessageProperties.class)
class ClusterControllerContractTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FakeClusterReadService clusterReadService;

    @Autowired
    private FakeClusterCreateCommandService clusterCreateCommandService;

    @Autowired
    private FakeClusterDeleteCommandService clusterDeleteCommandService;

    @Test
    void listClustersReturnsWrappedContractAndNoDisplayTextFields() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/clusters")
                        .param("keyword", "ch")
                        .param("phase", "RUNNING")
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
                .doesNotContain("password")
                .doesNotContain("secret")
                .doesNotContain("token")
                .doesNotContain("kubeconfig");
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) body.get("returnMessage");
        assertThat(payload).containsEntry("page", 1).containsEntry("size", 20).containsEntry("total", 1);
        assertThat(clusterReadService.lastPhase).isEqualTo(ClusterLifecyclePhase.RUNNING);
    }

    @Test
    void detailResourcesAndEventsReturnSeparateWrappedPayloads() throws Exception {
        assertSuccessfulPayload(get("/api/clusters/cluster-a"), "id", "cluster-a");
        assertSuccessfulPayload(get("/api/clusters/cluster-a/resources"), "clusterId", "cluster-a");
        assertSuccessfulPayload(get("/api/clusters/cluster-a/events").param("limit", "10"), "clusterId", "cluster-a");
        assertThat(clusterReadService.lastEventLimit).isEqualTo(10);
    }

    @Test
    void missingClusterReturnsBusiness404() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/clusters/missing"))
                .andExpect(status().isNotFound())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertError(body, "-404101", "集群不存在");
    }

    @Test
    void invalidQueryParametersReturnExistingGeneric400() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/clusters").param("page", "0"))
                .andExpect(status().isBadRequest())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertError(body, "-400001", "参数校验错误");
    }

    @Test
    void createClusterReturnsWrappedPendingTaskAndDefaultsMonitoringEnabled() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/clusters")
                        .contentType("application/json")
                        .content("""
                                {
                                  "name": "ch-prod",
                                  "namespace": "analytics-prod",
                                  "clickHouseReplicas": 2,
                                  "clickHouseCpu": "2",
                                  "clickHouseMemory": "4Gi",
                                  "clickHouseDiskSize": "20Gi",
                                  "storageClass": "standard"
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
                .containsEntry("clusterId", "cluster-created")
                .containsEntry("taskId", "task-created")
                .containsEntry("taskStatus", "PENDING");
        assertThat(clusterCreateCommandService.lastRequest.monitoringEnabled()).isTrue();
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("password")
                .doesNotContain("manifest")
                .doesNotContain("params")
                .doesNotContain("secret")
                .doesNotContain("token")
                .doesNotContain("kubeconfig");
    }

    @Test
    void createClusterValidationAndPreflightFailuresUseConfirmedBusinessCodes() throws Exception {
        MvcResult invalid = mockMvc.perform(post("/api/clusters")
                        .contentType("application/json")
                        .content("""
                                {
                                  "name": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                                  "namespace": "analytics-prod",
                                  "clickHouseReplicas": 2,
                                  "clickHouseCpu": "2",
                                  "clickHouseMemory": "4Gi",
                                  "clickHouseDiskSize": "20Gi"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andReturn();
        assertError(responseBody(invalid), "-400001", "参数校验错误");

        assertCreateBusinessError("conflict", 409, "-409102", "集群名称冲突");
        assertCreateBusinessError("missing-ns", 404, "-404103", "Kubernetes Namespace 不存在");
    }

    @Test
    void createClusterResidualConflictReturnsBlockersPayloadWithoutSensitiveFields() throws Exception {
        MvcResult result = mockMvc.perform(createRequest("residual"))
                .andExpect(status().isConflict())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertThat(body.get("returnCode")).isEqualTo("-409103");
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) body.get("returnMessage");
        assertThat(payload).containsEntry("message", "存在同名残留 Kubernetes 资源");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> blockers = (List<Map<String, Object>>) payload.get("blockers");
        assertThat(blockers).containsExactly(Map.of(
                "kind", "UnitSet",
                "namespace", "analytics-prod",
                "name", "residual-clickhouse"));
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("password")
                .doesNotContain("stack")
                .doesNotContain("kubeconfig");
    }

    @Test
    void deleteClusterReturnsWrappedPendingTaskAndNoSensitiveFields() throws Exception {
        MvcResult result = mockMvc.perform(delete("/api/clusters/cluster-a"))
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
                .containsEntry("taskId", "task-delete")
                .containsEntry("taskStatus", "PENDING");
        assertThat(clusterDeleteCommandService.lastClusterId).isEqualTo("cluster-a");
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("password")
                .doesNotContain("Secret data")
                .doesNotContain("manifest")
                .doesNotContain("params")
                .doesNotContain("stack")
                .doesNotContain("token")
                .doesNotContain("kubeconfig");
    }

    @Test
    void deleteClusterBusinessErrorsUseConfirmedCodes() throws Exception {
        MvcResult missing = mockMvc.perform(delete("/api/clusters/missing"))
                .andExpect(status().isNotFound())
                .andReturn();
        assertError(responseBody(missing), "-404101", "集群不存在");

        MvcResult stateConflict = mockMvc.perform(delete("/api/clusters/state-conflict"))
                .andExpect(status().isConflict())
                .andReturn();
        assertError(responseBody(stateConflict), "-409104", "当前集群状态不允许删除");

        MvcResult activeTaskConflict = mockMvc.perform(delete("/api/clusters/active-task"))
                .andExpect(status().isConflict())
                .andReturn();
        assertError(responseBody(activeTaskConflict), "-409101", "集群已有任务执行中");
    }

    @Test
    void onlyCreateDeleteAndReadBusinessEndpointsExistInThisPhase() throws Exception {
        mockMvc.perform(put("/api/clusters/cluster-a")).andExpect(status().isMethodNotAllowed());
        mockMvc.perform(patch("/api/clusters/cluster-a")).andExpect(status().isMethodNotAllowed());
    }

    private void assertSuccessfulPayload(
            org.springframework.test.web.servlet.RequestBuilder requestBuilder,
            String fieldName,
            String expectedValue) throws Exception {
        MvcResult result = mockMvc.perform(requestBuilder)
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertTidHeaderMatchesBody(result, body);
        assertThat(body.get("returnCode")).isEqualTo("0");
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) body.get("returnMessage");
        assertThat(payload).containsEntry(fieldName, expectedValue);
    }

    private void assertCreateBusinessError(
            String name,
            int expectedStatus,
            String expectedCode,
            String expectedMessage) throws Exception {
        MvcResult result = mockMvc.perform(createRequest(name))
                .andExpect(status().is(expectedStatus))
                .andReturn();
        assertError(responseBody(result), expectedCode, expectedMessage);
    }

    private org.springframework.test.web.servlet.RequestBuilder createRequest(String name) {
        return post("/api/clusters")
                .contentType("application/json")
                .content("""
                        {
                          "name": "%s",
                          "namespace": "analytics-prod",
                          "clickHouseReplicas": 2,
                          "clickHouseCpu": "2",
                          "clickHouseMemory": "4Gi",
                          "clickHouseDiskSize": "20Gi",
                          "storageClass": "standard",
                          "monitoringEnabled": true
                        }
                        """.formatted(name));
    }

    @TestConfiguration
    static class FakeServiceConfiguration {
        @Bean
        FakeClusterReadService clusterReadService() {
            return new FakeClusterReadService();
        }

        @Bean
        FakeClusterCreateCommandService clusterCreateCommandService() {
            return new FakeClusterCreateCommandService();
        }

        @Bean
        FakeClusterDeleteCommandService clusterDeleteCommandService() {
            return new FakeClusterDeleteCommandService();
        }
    }

    static final class FakeClusterReadService extends ClusterReadService {
        private ClusterLifecyclePhase lastPhase;
        private int lastEventLimit;

        FakeClusterReadService() {
            super(null, null, null, null);
        }

        @Override
        public ClusterListResponse listClusters(String keyword, ClusterLifecyclePhase phase, int page, int size) {
            lastPhase = phase;
            return new ClusterListResponse(
                    List.of(new ClusterListItemResponse(
                            "cluster-a",
                            "ch-a",
                            "analytics",
                            2,
                            3,
                            "RUNNING",
                            readiness(),
                            new ClusterMonitoringResponse(true, "NOT_CHECKED"),
                            new LastOperationResponse("task-a", "HEALTH_DIAGNOSIS", "SUCCEEDED", "2026-06-01 10:35:00"),
                            "2026-06-01 10:30:00")),
                    page,
                    size,
                    1);
        }

        @Override
        public ClusterDetailResponse getCluster(String clusterId) {
            if ("missing".equals(clusterId)) {
                throw new BusinessException(ApiErrorCode.CLUSTER_NOT_FOUND);
            }
            return new ClusterDetailResponse(
                    clusterId,
                    "ch-a",
                    "analytics",
                    "26.3.9.8",
                    new ClusterSpecResponse(2, 3, "2", "4Gi", "100Gi", "standard", true),
                    "RUNNING",
                    readiness(),
                    new ClusterMonitoringResponse(true, "NOT_CHECKED"),
                    List.of(),
                    null,
                    "2026-06-01 10:30:00",
                    "2026-06-01 10:31:00");
        }

        @Override
        public ClusterResourcesResponse getResources(String clusterId) {
            return new ClusterResourcesResponse(
                    clusterId,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(new ServiceResourceResponse(
                            "CLICKHOUSE",
                            "ch-a",
                            "analytics",
                            "ClusterIP",
                            List.of(new ServicePortResponse("http", 8123, "TCP")),
                            "10.0.0.1")),
                    List.of(),
                    0);
        }

        @Override
        public ClusterEventsResponse getEvents(String clusterId, int limit) {
            lastEventLimit = limit;
            return new ClusterEventsResponse(
                    clusterId,
                    List.of(new EventSnapshotResponse(
                            "Warning",
                            "FailedScheduling",
                            "0/3 nodes are available",
                            "Pod",
                            "ch-a-0",
                            LocalDateTime.of(2026, 6, 1, 10, 30, 0),
                            LocalDateTime.of(2026, 6, 1, 10, 31, 0),
                            3)),
                    limit);
        }

        private ClusterReadinessResponse readiness() {
            return new ClusterReadinessResponse(
                    ReadinessStatus.READY,
                    ReadinessReasonCode.ALL_EXPECTED_REPLICAS_READY,
                    Map.of(
                            "clickHouseExpected", 2,
                            "clickHouseReady", 2,
                            "keeperExpected", 3,
                            "keeperReady", 3));
        }
    }

    static final class FakeClusterCreateCommandService extends ClusterCreateCommandService {
        private CreateClusterRequest lastRequest;

        FakeClusterCreateCommandService() {
            super(null, null, null, null, null, null, null, null, null);
        }

        @Override
        public ClusterCreateResponse create(CreateClusterRequest request) {
            lastRequest = request;
            if ("conflict".equals(request.name())) {
                throw new BusinessException(ApiErrorCode.CLUSTER_NAME_CONFLICT);
            }
            if ("missing-ns".equals(request.name())) {
                throw new BusinessException(ApiErrorCode.KUBERNETES_NAMESPACE_NOT_FOUND);
            }
            if ("residual".equals(request.name())) {
                throw new BusinessException(
                        ApiErrorCode.CLUSTER_RESIDUAL_RESOURCE_EXISTS,
                        Map.of(
                                "message", "存在同名残留 Kubernetes 资源",
                                "blockers", List.of(Map.of(
                                        "kind", "UnitSet",
                                        "namespace", request.namespace(),
                                        "name", "residual-clickhouse"))));
            }
            return new ClusterCreateResponse("cluster-created", "task-created", "PENDING");
        }
    }

    static final class FakeClusterDeleteCommandService extends ClusterDeleteCommandService {
        private String lastClusterId;

        FakeClusterDeleteCommandService() {
            super(null, null, null, null, null, null);
        }

        @Override
        public ClusterDeleteResponse delete(String clusterId) {
            lastClusterId = clusterId;
            if ("missing".equals(clusterId)) {
                throw new BusinessException(ApiErrorCode.CLUSTER_NOT_FOUND);
            }
            if ("state-conflict".equals(clusterId)) {
                throw new BusinessException(ApiErrorCode.CLUSTER_DELETE_STATE_CONFLICT);
            }
            if ("active-task".equals(clusterId)) {
                throw new BusinessException(ApiErrorCode.ACTIVE_TASK_CONFLICT);
            }
            return new ClusterDeleteResponse(clusterId, "task-delete", "PENDING");
        }
    }
}
