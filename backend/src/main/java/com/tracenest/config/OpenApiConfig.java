package com.tracenest.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI / Swagger configuration for TraceNest REST APIs.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI traceNestOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("TraceNest Observability & Intelligent Debugging API")
                        .version("v1")
                        .description("Standardized /api/v1/* REST APIs for distributed trace ingestion (OTLP/HTTP), "
                                + "trace & critical-path analysis, anomaly detection, root cause analysis (RCA), "
                                + "service health monitoring & probe history, and alerting "
                                + "(plus short read-only compatibility aliases /api/health and /api/alerts).")
                        .license(new License().name("MIT")));
    }
}
