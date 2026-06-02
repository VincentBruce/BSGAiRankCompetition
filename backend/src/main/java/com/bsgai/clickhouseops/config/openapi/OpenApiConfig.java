package com.bsgai.clickhouseops.config.openapi;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI clickHouseOpsOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ClickHouse Operations Control Plane API")
                        .version("0.1.0"));
    }
}
