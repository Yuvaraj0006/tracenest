package com.tracenest.tracing.config;

import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenTelemetryConfig – Configures W3C context propagation and tracing runtime settings.
 */
@Configuration
public class OpenTelemetryConfig {

    /**
     * Ensures standard W3C traceparent and tracestate headers are used for
     * cross-service context propagation.
     */
    @Bean
    public ContextPropagators contextPropagators() {
        return ContextPropagators.create(W3CTraceContextPropagator.getInstance());
    }
}
