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
import com.bsgai.clickhouseops.controller.CredentialController;
import com.bsgai.clickhouseops.dto.credential.CredentialAuditItemResponse;
import com.bsgai.clickhouseops.dto.credential.CredentialAuditListResponse;
import com.bsgai.clickhouseops.dto.credential.CredentialMetadataResponse;
import com.bsgai.clickhouseops.dto.credential.CredentialResetResponse;
import com.bsgai.clickhouseops.dto.credential.CredentialSecretRefResponse;
import com.bsgai.clickhouseops.dto.credential.CredentialViewResponse;
import com.bsgai.clickhouseops.exception.ApiErrorCode;
import com.bsgai.clickhouseops.exception.BusinessException;
import com.bsgai.clickhouseops.exception.GlobalExceptionHandler;
import com.bsgai.clickhouseops.service.credential.CredentialCommandService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@WebMvcTest(controllers = CredentialController.class)
@Import({CredentialControllerContractTest.FakeServiceConfiguration.class, GlobalExceptionHandler.class, TidFilter.class})
@EnableConfigurationProperties(ApiErrorMessageProperties.class)
class CredentialControllerContractTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FakeCredentialCommandService credentialCommandService;

    @BeforeEach
    void resetFakeService() {
        credentialCommandService.calls.clear();
    }

    @Test
    void metadataEndpointReturnsCredentialReferenceWithoutPassword() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/clusters/cluster-a/credential"))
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
                .containsEntry("username", "admin")
                .containsEntry("status", "ACTIVE");
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("runtime-password")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("ALTER USER");
    }

    @Test
    void viewAndCopyReturnPasswordOnlyOnSuccessfulPayloadAndUseSeparateActions() throws Exception {
        MvcResult view = mockMvc.perform(post("/api/clusters/cluster-a/credential/view"))
                .andExpect(status().isOk())
                .andReturn();
        MvcResult copy = mockMvc.perform(post("/api/clusters/cluster-a/credential/copy"))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(view.getResponse().getContentAsString()).contains("\"password\":\"runtime-password\"");
        assertThat(copy.getResponse().getContentAsString()).contains("\"password\":\"runtime-password\"");
        assertThat(credentialCommandService.calls).containsExactly("view:cluster-a", "copy:cluster-a");
    }

    @Test
    void resetEndpointReturnsOnlyPendingTaskAndNeverReturnsGeneratedPassword() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/clusters/cluster-a/credential/reset"))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        assertThat(body.get("returnCode")).isEqualTo("0");
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) body.get("returnMessage");
        assertThat(payload)
                .containsEntry("taskId", "task-reset")
                .containsEntry("type", "CREDENTIAL_RESET")
                .containsEntry("status", "PENDING");
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("new-runtime-password")
                .doesNotContain("old-runtime-password")
                .doesNotContain("Secret data")
                .doesNotContain("ALTER USER")
                .doesNotContain("jdbc:clickhouse://");
    }

    @Test
    void auditEndpointReturnsNewestAuditItemsWithoutSensitiveFields() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/clusters/cluster-a/credential/audits"))
                .andExpect(status().isOk())
                .andReturn();

        Map<String, Object> body = responseBody(result);
        assertEnvelope(body);
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) body.get("returnMessage");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) payload.get("items");
        assertThat(items.getFirst())
                .containsEntry("action", "VIEW")
                .containsEntry("result", "SUCCEEDED")
                .containsEntry("actor", "system-admin");
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("runtime-password")
                .doesNotContain("Secret data")
                .doesNotContain("jdbc:clickhouse://")
                .doesNotContain("ALTER USER");
    }

    @Test
    void credentialBusinessErrorsUseConfirmedCodesAndSanitizedMessages() throws Exception {
        MvcResult missing = mockMvc.perform(get("/api/clusters/missing/credential"))
                .andExpect(status().isNotFound())
                .andReturn();
        assertError(responseBody(missing), "-404104", "凭据不存在或 Secret 不可安全读取");

        MvcResult conflict = mockMvc.perform(post("/api/clusters/out-of-sync/credential/view"))
                .andExpect(status().isConflict())
                .andReturn();
        assertError(responseBody(conflict), "-409105", "当前凭据状态不允许该操作");
        assertThat(conflict.getResponse().getContentAsString())
                .doesNotContain("runtime-password")
                .doesNotContain("stack")
                .doesNotContain("jdbc:clickhouse://");
    }

    @TestConfiguration
    static class FakeServiceConfiguration {
        @Bean
        FakeCredentialCommandService credentialCommandService() {
            return new FakeCredentialCommandService();
        }
    }

    static final class FakeCredentialCommandService extends CredentialCommandService {
        private final List<String> calls = new java.util.ArrayList<>();

        FakeCredentialCommandService() {
            super(null, null, null, null, null, null, null, null);
        }

        @Override
        public CredentialMetadataResponse getCredential(String clusterId) {
            if ("missing".equals(clusterId)) {
                throw new BusinessException(ApiErrorCode.CREDENTIAL_NOT_FOUND);
            }
            return new CredentialMetadataResponse(
                    clusterId,
                    "admin",
                    "ACTIVE",
                    new CredentialSecretRefResponse("analytics", "ch-a-credentials", "password"),
                    null,
                    null,
                    null);
        }

        @Override
        public CredentialViewResponse view(String clusterId) {
            calls.add("view:" + clusterId);
            if ("out-of-sync".equals(clusterId)) {
                throw new BusinessException(ApiErrorCode.CREDENTIAL_STATE_CONFLICT);
            }
            return new CredentialViewResponse(clusterId, "admin", "ACTIVE", "runtime-password");
        }

        @Override
        public CredentialViewResponse copy(String clusterId) {
            calls.add("copy:" + clusterId);
            return new CredentialViewResponse(clusterId, "admin", "ACTIVE", "runtime-password");
        }

        @Override
        public CredentialResetResponse reset(String clusterId) {
            return new CredentialResetResponse("task-reset", "CREDENTIAL_RESET", "PENDING");
        }

        @Override
        public CredentialAuditListResponse listAudits(String clusterId) {
            return new CredentialAuditListResponse(List.of(new CredentialAuditItemResponse(
                    "audit-a",
                    "VIEW",
                    "SUCCEEDED",
                    "system-admin",
                    null,
                    "2026-06-05 10:30:00")));
        }
    }
}
