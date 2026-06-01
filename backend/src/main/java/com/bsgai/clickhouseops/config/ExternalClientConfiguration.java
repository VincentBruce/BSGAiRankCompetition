package com.bsgai.clickhouseops.config;

import com.bsgai.clickhouseops.client.ClickHouseJdbcSqlExecutor;
import com.bsgai.clickhouseops.client.ClickHouseSqlExecutor;
import com.bsgai.clickhouseops.client.Fabric8KubernetesAdapter;
import com.bsgai.clickhouseops.client.KubernetesAdapter;
import com.bsgai.clickhouseops.client.PrometheusAdapter;
import com.bsgai.clickhouseops.client.PrometheusRestClientAdapter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

@Configuration
public class ExternalClientConfiguration {

    @Bean(destroyMethod = "close")
    KubernetesAdapter kubernetesAdapter(KubernetesExternalProperties properties) {
        return new Fabric8KubernetesAdapter(properties);
    }

    @Bean
    ClickHouseSqlExecutor clickHouseSqlExecutor(ClickHouseExternalProperties properties) {
        return new ClickHouseJdbcSqlExecutor(properties);
    }

    @Bean
    PrometheusAdapter prometheusAdapter(PrometheusExternalProperties properties, ObjectMapper objectMapper) {
        return new PrometheusRestClientAdapter(properties, objectMapper);
    }
}
