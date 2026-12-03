package com.api.apiadmin.config;

import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class Knife4jConfig {

    @Bean
    public GroupedOpenApi adminApi() {
        return GroupedOpenApi.builder()
                .group("api-admin")
                .pathsToMatch("/**")
                .packagesToScan("com.api.apiadmin.controller")
                .build();
    }
}
