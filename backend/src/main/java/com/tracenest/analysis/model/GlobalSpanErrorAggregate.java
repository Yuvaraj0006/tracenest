package com.tracenest.analysis.model;

/**
 * GlobalSpanErrorAggregate – JPQL constructor projection for total vs. error spans.
 */
public record GlobalSpanErrorAggregate(
        Long totalSpans,
        Long errorSpans
) {
    public GlobalSpanErrorAggregate {
        totalSpans = totalSpans != null ? totalSpans : 0L;
        errorSpans = errorSpans != null ? errorSpans : 0L;
    }
}
