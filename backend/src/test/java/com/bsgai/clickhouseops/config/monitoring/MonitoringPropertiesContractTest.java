package com.bsgai.clickhouseops.config.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class MonitoringPropertiesContractTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfig.class);

    @Test
    void collectionBudgetDefaultsToTenSeconds() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(MonitoringProperties.class).getCollectionBudget())
                    .isEqualTo(Duration.ofSeconds(10));
        });
    }

    @Test
    void collectionBudgetMustBePositive() {
        contextRunner
                .withPropertyValues("clickhouse-ops.monitoring.collection-budget=0ms")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("collectionBudget");
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(MonitoringProperties.class)
    static class PropertiesConfig {
    }
}
