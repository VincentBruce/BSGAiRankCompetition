package com.bsgai.clickhouseops.config.external;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class ExternalPropertiesContractTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfig.class);

    @Test
    void kubernetesKubeconfigModeRequiresKubeconfigPath() {
        contextRunner
                .withPropertyValues("clickhouse-ops.external.kubernetes.mode=KUBECONFIG")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("kubeconfigPath");
                });
    }

    @Test
    void kubernetesInClusterModeDoesNotRequireKubeconfigPath() {
        contextRunner
                .withPropertyValues("clickhouse-ops.external.kubernetes.mode=IN_CLUSTER")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    KubernetesExternalProperties properties = context.getBean(KubernetesExternalProperties.class);
                    assertThat(properties.getMode()).isEqualTo(KubernetesExternalProperties.Mode.IN_CLUSTER);
                    assertThat(properties.getKubeconfigPath()).isNull();
                });
    }

    @Test
    void externalTimeoutsMustBePositive() {
        contextRunner
                .withPropertyValues("clickhouse-ops.external.kubernetes.connect-timeout=0ms")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("connectTimeout");
                });

        contextRunner
                .withPropertyValues("clickhouse-ops.external.clickhouse.socket-timeout=0ms")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("socketTimeout");
                });

        contextRunner
                .withPropertyValues("clickhouse-ops.external.prometheus.read-timeout=0ms")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("readTimeout");
                });
    }

    @Test
    void prometheusBaseUrlMayBeUnset() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            PrometheusExternalProperties properties = context.getBean(PrometheusExternalProperties.class);
            assertThat(properties.getBaseUrl()).isNull();
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({
            KubernetesExternalProperties.class,
            ClickHouseExternalProperties.class,
            PrometheusExternalProperties.class
    })
    static class PropertiesConfig {
    }
}
