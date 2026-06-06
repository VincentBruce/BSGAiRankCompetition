package com.bsgai.clickhouseops.service.cluster.restart;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "clickhouse-ops.rolling-restart")
public class RollingRestartProperties {

    @NotNull
    private Duration taskTimeout = Duration.ofMinutes(30);

    @NotNull
    private Duration pollInterval = Duration.ofSeconds(5);

    public Duration getTaskTimeout() {
        return taskTimeout;
    }

    public void setTaskTimeout(Duration taskTimeout) {
        this.taskTimeout = taskTimeout;
    }

    public Duration getPollInterval() {
        return pollInterval;
    }

    public void setPollInterval(Duration pollInterval) {
        this.pollInterval = pollInterval;
    }

    @AssertTrue(message = "taskTimeout must be positive")
    public boolean isTaskTimeoutPositive() {
        return isPositive(taskTimeout);
    }

    @AssertTrue(message = "pollInterval must be positive")
    public boolean isPollIntervalPositive() {
        return isPositive(pollInterval);
    }

    private boolean isPositive(Duration duration) {
        return duration != null && !duration.isZero() && !duration.isNegative();
    }
}
