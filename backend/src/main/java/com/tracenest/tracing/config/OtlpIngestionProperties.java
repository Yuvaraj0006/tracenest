package com.tracenest.tracing.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for OTLP/HTTP trace ingestion.
 */
@Component
@ConfigurationProperties(prefix = "tracenest.otlp")
@Getter
@Setter
public class OtlpIngestionProperties {

    /**
     * Optional shared secret checked against the x-tracenest-api-key header.
     * Authentication is disabled when blank.
     */
    private String apiKey = "";

    /**
     * Maximum allowed OTLP request payload size in bytes (after optional decompression).
     */
    private int maxPayloadBytes = 5 * 1024 * 1024;
}
