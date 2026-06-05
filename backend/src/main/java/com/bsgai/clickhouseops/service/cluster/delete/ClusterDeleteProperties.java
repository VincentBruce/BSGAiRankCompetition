package com.bsgai.clickhouseops.service.cluster.delete;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "clickhouse-ops.cluster-delete")
public class ClusterDeleteProperties {

    @NotNull
    private Duration taskTimeout = Duration.ofMinutes(60);

    @NotNull
    private Duration residualPollInterval = Duration.ofSeconds(5);

    @NotNull
    private Duration lifecycleReconcileInterval = Duration.ofSeconds(30);

    public Duration getTaskTimeout() {
        return taskTimeout;
    }

    public void setTaskTimeout(Duration taskTimeout) {
        this.taskTimeout = taskTimeout;
    }

    public Duration getResidualPollInterval() {
        return residualPollInterval;
    }

    public void setResidualPollInterval(Duration residualPollInterval) {
        this.residualPollInterval = residualPollInterval;
    }

    public Duration getLifecycleReconcileInterval() {
        return lifecycleReconcileInterval;
    }

    public void setLifecycleReconcileInterval(Duration lifecycleReconcileInterval) {
        this.lifecycleReconcileInterval = lifecycleReconcileInterval;
    }

    @AssertTrue(message = "taskTimeout must be positive")
    public boolean isTaskTimeoutPositive() {
        return isPositive(taskTimeout);
    }

    @AssertTrue(message = "residualPollInterval must be positive")
    public boolean isResidualPollIntervalPositive() {
        return isPositive(residualPollInterval);
    }

    @AssertTrue(message = "lifecycleReconcileInterval must be positive")
    public boolean isLifecycleReconcileIntervalPositive() {
        return isPositive(lifecycleReconcileInterval);
    }

    private boolean isPositive(Duration duration) {
        return duration != null && !duration.isZero() && !duration.isNegative();
    }
}
