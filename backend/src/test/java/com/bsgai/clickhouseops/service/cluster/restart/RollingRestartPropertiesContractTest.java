package com.bsgai.clickhouseops.service.cluster.restart;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class RollingRestartPropertiesContractTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfig.class);

    @Test
    void rollingRestartDefaultsMatchConfirmedRuntimeContract() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            RollingRestartProperties properties = context.getBean(RollingRestartProperties.class);
            assertThat(properties.getTaskTimeout()).isEqualTo(Duration.ofMinutes(30));
            assertThat(properties.getPollInterval()).isEqualTo(Duration.ofSeconds(5));
        });
    }

    @Test
    void taskTimeoutMustBePositive() {
        contextRunner
                .withPropertyValues("clickhouse-ops.rolling-restart.task-timeout=0ms")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("taskTimeout");
                });
    }

    @Test
    void pollIntervalMustBePositive() {
        contextRunner
                .withPropertyValues("clickhouse-ops.rolling-restart.poll-interval=0ms")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("pollInterval");
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(RollingRestartProperties.class)
    static class PropertiesConfig {
    }
}
