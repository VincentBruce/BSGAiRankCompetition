package com.bsgai.clickhouseops.client.kubernetes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bsgai.clickhouseops.client.common.ExternalErrorType;
import com.bsgai.clickhouseops.client.common.ExternalSystem;
import com.bsgai.clickhouseops.client.common.ExternalSystemException;
import com.bsgai.clickhouseops.config.external.KubernetesExternalProperties;
import io.fabric8.kubernetes.client.KubernetesClientException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KubernetesExternalContractTest {

    @TempDir
    private Path tempDir;

    @Test
    void mapperClassifiesFabric8TimeoutAndHttpStatusFailures() {
        assertThat(KubernetesExceptionMapper.map(
                        new KubernetesClientException("request timed out", new SocketTimeoutException("timed out")))
                .getType()).isEqualTo(ExternalErrorType.TIMEOUT);
        assertThat(KubernetesExceptionMapper.map(new KubernetesClientException("forbidden", 403, null))
                .getType()).isEqualTo(ExternalErrorType.FORBIDDEN);
        assertThat(KubernetesExceptionMapper.map(new KubernetesClientException("not found", 404, null))
                .getType()).isEqualTo(ExternalErrorType.NOT_FOUND);
        assertThat(KubernetesExceptionMapper.map(new KubernetesClientException("conflict", 409, null))
                .getType()).isEqualTo(ExternalErrorType.CONFLICT);
    }

    @Test
    void mapperClassifiesNetworkAuthAndUnknownFailures() {
        assertThat(KubernetesExceptionMapper.map(
                        new KubernetesClientException("connection refused", new ConnectException("refused")))
                .getType()).isEqualTo(ExternalErrorType.UNAVAILABLE);
        assertThat(KubernetesExceptionMapper.map(new KubernetesClientException("Unauthorized", 401, null))
                .getType()).isEqualTo(ExternalErrorType.AUTHENTICATION_FAILED);
        assertThat(KubernetesExceptionMapper.map(new KubernetesClientException("unclassified"))
                .getType()).isEqualTo(ExternalErrorType.UNKNOWN);
    }

    @Test
    void missingKubeconfigPathIsMisconfiguredWithoutRealNetworkCall() {
        KubernetesExternalProperties properties = new KubernetesExternalProperties();
        properties.setMode(KubernetesExternalProperties.Mode.KUBECONFIG);
        properties.setKubeconfigPath(tempDir.resolve("missing-config").toString());

        Fabric8KubernetesAdapter adapter = new Fabric8KubernetesAdapter(properties);

        assertThatThrownBy(adapter::validateConfiguration)
                .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                    assertThat(exception.getSystem()).isEqualTo(ExternalSystem.KUBERNETES);
                    assertThat(exception.getType()).isEqualTo(ExternalErrorType.MISCONFIGURED);
                    assertThat(exception.getCause()).isNull();
                    assertThat(exception.getMessage().toLowerCase()).doesNotContain("kubeconfig");
                });
    }

    @Test
    void nonRegularKubeconfigPathIsMisconfiguredWithoutRealNetworkCall() {
        KubernetesExternalProperties properties = new KubernetesExternalProperties();
        properties.setMode(KubernetesExternalProperties.Mode.KUBECONFIG);
        properties.setKubeconfigPath(tempDir.toString());

        Fabric8KubernetesAdapter adapter = new Fabric8KubernetesAdapter(properties);

        assertThatThrownBy(adapter::validateConfiguration)
                .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                    assertThat(exception.getSystem()).isEqualTo(ExternalSystem.KUBERNETES);
                    assertThat(exception.getType()).isEqualTo(ExternalErrorType.MISCONFIGURED);
                    assertThat(exception.getCause()).isNull();
                });
    }

    @Test
    void unparsableKubeconfigIsMisconfiguredWithoutLeakingContent() throws Exception {
        Path invalidKubeconfig = tempDir.resolve("invalid-config");
        Files.writeString(invalidKubeconfig, "password: masked\nclusters: [");
        KubernetesExternalProperties properties = new KubernetesExternalProperties();
        properties.setMode(KubernetesExternalProperties.Mode.KUBECONFIG);
        properties.setKubeconfigPath(invalidKubeconfig.toString());

        Fabric8KubernetesAdapter adapter = new Fabric8KubernetesAdapter(properties);

        assertThatThrownBy(adapter::validateConfiguration)
                .isInstanceOfSatisfying(ExternalSystemException.class, exception -> {
                    assertThat(exception.getSystem()).isEqualTo(ExternalSystem.KUBERNETES);
                    assertThat(exception.getType()).isEqualTo(ExternalErrorType.MISCONFIGURED);
                    assertThat(exception.getCause()).isNull();
                    assertThat(exception.getMessage().toLowerCase())
                            .doesNotContain("password")
                            .doesNotContain("clusters");
                });
    }
}
