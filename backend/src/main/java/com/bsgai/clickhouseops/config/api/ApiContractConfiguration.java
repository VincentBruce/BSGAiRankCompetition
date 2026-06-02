package com.bsgai.clickhouseops.config.api;

import com.bsgai.clickhouseops.config.external.ClickHouseExternalProperties;
import com.bsgai.clickhouseops.config.external.KubernetesExternalProperties;
import com.bsgai.clickhouseops.config.external.PrometheusExternalProperties;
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
