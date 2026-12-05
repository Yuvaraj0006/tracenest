package com.tracenest.analysis.model;

/**
 * ServiceSpanAggregate – JPQL constructor projection holding database-aggregated
 * span counts and error span counts per microservice.
 */
public record ServiceSpanAggregate(
        String serviceName,
        Long totalSpans,
        Long errorSpans
) {
    public ServiceSpanAggregate {
        totalSpans = totalSpans != null ? totalSpans : 0L;
        errorSpans = errorSpans != null ? errorSpans : 0L;
    }
}
