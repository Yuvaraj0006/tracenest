package com.tracenest.analysis.model;

/**
 * ServiceTraceAggregate – JPQL constructor projection holding database-aggregated
 * trace performance and HTTP error statistics per microservice.
 */
public record ServiceTraceAggregate(
        String serviceName,
        Long totalRequests,
        Double averageResponseTimeMs,
        Long minResponseTimeMs,
        Long maxResponseTimeMs,
        Long errorCount
) {
    public ServiceTraceAggregate {
        totalRequests = totalRequests != null ? totalRequests : 0L;
        averageResponseTimeMs = averageResponseTimeMs != null ? averageResponseTimeMs : 0.0;
        minResponseTimeMs = minResponseTimeMs != null ? minResponseTimeMs : 0L;
        maxResponseTimeMs = maxResponseTimeMs != null ? maxResponseTimeMs : 0L;
        errorCount = errorCount != null ? errorCount : 0L;
    }
}
