package com.bsgai.clickhouseops.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({
        ApiErrorMessageProperties.class,
        KubernetesExternalProperties.class,
        ClickHouseExternalProperties.class,
        PrometheusExternalProperties.class
})
public class ApiContractConfiguration {
}
