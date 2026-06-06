package com.bsgai.clickhouseops.service.cluster.scale;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(ScaleUpProperties.class)
class ScaleUpConfiguration {
}
