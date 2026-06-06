package com.bsgai.clickhouseops.service.cluster.restart;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(RollingRestartProperties.class)
class RollingRestartConfiguration {
}
