package com.bsgai.clickhouseops.config.external;

import com.bsgai.clickhouseops.client.clickhouse.ClickHouseJdbcSqlExecutor;
import com.bsgai.clickhouseops.client.clickhouse.ClickHouseSqlExecutor;
import com.bsgai.clickhouseops.client.kubernetes.Fabric8KubernetesAdapter;
import com.bsgai.clickhouseops.client.kubernetes.KubernetesAdapter;
import com.bsgai.clickhouseops.client.prometheus.PrometheusAdapter;
import com.bsgai.clickhouseops.client.prometheus.PrometheusRestClientAdapter;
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
