package com.tracenest.analysis.model;

/**
 * GlobalTraceErrorAggregate – JPQL constructor projection for total vs. failed HTTP traces.
 */
public record GlobalTraceErrorAggregate(
        Long totalTraces,
        Long failedTraces
) {
    public GlobalTraceErrorAggregate {
        totalTraces = totalTraces != null ? totalTraces : 0L;
        failedTraces = failedTraces != null ? failedTraces : 0L;
    }
}
