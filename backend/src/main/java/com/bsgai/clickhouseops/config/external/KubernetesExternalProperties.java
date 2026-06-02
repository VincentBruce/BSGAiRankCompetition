package com.bsgai.clickhouseops.config.external;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "clickhouse-ops.external.kubernetes")
public class KubernetesExternalProperties {

    public enum Mode {
        IN_CLUSTER,
        KUBECONFIG
    }

    @NotNull
    private Mode mode = Mode.IN_CLUSTER;

    private String kubeconfigPath;

    @NotBlank
    private String defaultNamespace = "default";

    @NotNull
    private Duration connectTimeout = Duration.ofSeconds(5);

    @NotNull
    private Duration requestTimeout = Duration.ofSeconds(30);

    public Mode getMode() {
        return mode;
    }

    public void setMode(Mode mode) {
        this.mode = mode;
    }

    public String getKubeconfigPath() {
        return kubeconfigPath;
    }

    public void setKubeconfigPath(String kubeconfigPath) {
        this.kubeconfigPath = kubeconfigPath;
    }

    public String getDefaultNamespace() {
        return defaultNamespace;
    }

    public void setDefaultNamespace(String defaultNamespace) {
        this.defaultNamespace = defaultNamespace;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getRequestTimeout() {
        return requestTimeout;
    }

    public void setRequestTimeout(Duration requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    @AssertTrue(message = "kubeconfigPath must be set when mode is KUBECONFIG")
    public boolean isKubeconfigPathPresentWhenRequired() {
        return mode != Mode.KUBECONFIG || (kubeconfigPath != null && !kubeconfigPath.isBlank());
    }

    @AssertTrue(message = "connectTimeout must be positive")
    public boolean isConnectTimeoutPositive() {
        return isPositive(connectTimeout);
    }

    @AssertTrue(message = "requestTimeout must be positive")
    public boolean isRequestTimeoutPositive() {
        return isPositive(requestTimeout);
    }

    private boolean isPositive(Duration duration) {
        return duration != null && !duration.isZero() && !duration.isNegative();
    }
}
