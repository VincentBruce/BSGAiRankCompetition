package com.bsgai.clickhouseops.service.cluster.create;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "clickhouse-ops.cluster-create")
public class ClusterCreateProperties {

    @NotNull
    private Duration taskTimeout = Duration.ofMinutes(60);

    @NotNull
    private Duration readyPollInterval = Duration.ofSeconds(5);

    @NotNull
    private Duration lifecycleReconcileInterval = Duration.ofSeconds(30);

    @NotBlank
    private String jdbcUrlTemplate =
            "jdbc:clickhouse://{unitName}.{headlessService}.{namespace}.svc.cluster.local:8123/default";

    @NotBlank
    private String packageNamespace = "upm-system";

    public Duration getTaskTimeout() {
        return taskTimeout;
    }

    public void setTaskTimeout(Duration taskTimeout) {
        this.taskTimeout = taskTimeout;
    }

    public Duration getReadyPollInterval() {
        return readyPollInterval;
    }

    public void setReadyPollInterval(Duration readyPollInterval) {
        this.readyPollInterval = readyPollInterval;
    }

    public Duration getLifecycleReconcileInterval() {
        return lifecycleReconcileInterval;
    }

    public void setLifecycleReconcileInterval(Duration lifecycleReconcileInterval) {
        this.lifecycleReconcileInterval = lifecycleReconcileInterval;
    }

    public String getJdbcUrlTemplate() {
        return jdbcUrlTemplate;
    }

    public void setJdbcUrlTemplate(String jdbcUrlTemplate) {
        this.jdbcUrlTemplate = jdbcUrlTemplate;
    }

    public String getPackageNamespace() {
        return packageNamespace;
    }

    public void setPackageNamespace(String packageNamespace) {
        this.packageNamespace = packageNamespace;
    }

    @AssertTrue(message = "taskTimeout must be positive")
    public boolean isTaskTimeoutPositive() {
        return isPositive(taskTimeout);
    }

    @AssertTrue(message = "readyPollInterval must be positive")
    public boolean isReadyPollIntervalPositive() {
        return isPositive(readyPollInterval);
    }

    @AssertTrue(message = "lifecycleReconcileInterval must be positive")
    public boolean isLifecycleReconcileIntervalPositive() {
        return isPositive(lifecycleReconcileInterval);
    }

    private boolean isPositive(Duration duration) {
        return duration != null && !duration.isZero() && !duration.isNegative();
    }
}
