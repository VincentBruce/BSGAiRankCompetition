package com.bsgai.clickhouseops.config.monitoring;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "clickhouse-ops.monitoring")
public class MonitoringProperties {

    @NotNull
    private Duration collectionBudget = Duration.ofSeconds(10);

    public Duration getCollectionBudget() {
        return collectionBudget;
    }

    public void setCollectionBudget(Duration collectionBudget) {
        this.collectionBudget = collectionBudget;
    }

    @AssertTrue(message = "collectionBudget must be positive")
    public boolean isCollectionBudgetPositive() {
        return collectionBudget != null && !collectionBudget.isZero() && !collectionBudget.isNegative();
    }
}
