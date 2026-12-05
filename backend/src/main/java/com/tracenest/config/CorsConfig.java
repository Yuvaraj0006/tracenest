package com.tracenest.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;

/**
 * CorsConfig – Configures Cross-Origin Resource Sharing (CORS) using Spring Boot
 * property {@code tracenest.cors.allowed-origins} (bound from {@code CORS_ALLOWED_ORIGINS})
 * so tests and environments can configure origins cleanly via Spring properties.
 */
@Configuration
public class CorsConfig {

    private final String[] allowedOrigins;

    public CorsConfig(
            @Value("${tracenest.cors.allowed-origins:http://localhost:5173,http://localhost:3000}") String rawOrigins
    ) {
        this.allowedOrigins = Arrays.stream((rawOrigins == null ? "" : rawOrigins).split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toArray(String[]::new);
    }

    @Bean
    public WebMvcConfigurer corsConfigurer() {
        return new WebMvcConfigurer() {
            @Override
            public void addCorsMappings(CorsRegistry registry) {
                registry.addMapping("/v1/**")
                        .allowedOrigins(allowedOrigins)
                        .allowedMethods("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS")
                        .allowedHeaders("*")
                        .maxAge(3600);
            }
        };
    }
}
