package com.tracenest.analysis.analyzer;

import com.tracenest.analysis.model.ExecutionTimeMetrics;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * ExecutionTimeAnalyzer – Computes trace-level and span-level latency metrics using Java Streams.
 */
@Component
public class ExecutionTimeAnalyzer {

    /**
     * Analyze execution timings for a trace and its constituent spans.
     *
     * @param trace the root trace entity
     * @param spans spans belonging to the trace
     * @return computed timing summary (never null; safely handles empty span lists)
     */
    public ExecutionTimeMetrics analyze(TraceEntity trace, List<SpanEntity> spans) {
        long recordedTraceDuration = trace != null && trace.getDurationMs() != null
                ? Math.max(0L, trace.getDurationMs())
                : 0L;

        if (spans == null || spans.isEmpty()) {
            return new ExecutionTimeMetrics(
                    recordedTraceDuration,
                    0.0,
                    0L,
                    0L,
                    null,
                    null,
                    Collections.emptyMap(),
                    Collections.emptyMap()
            );
        }

        long spanWindowDuration = computeSpanWindowDurationMs(spans);
        long totalTraceDurationMs = Math.max(recordedTraceDuration, spanWindowDuration);

        LongSummaryStatistics stats = spans.stream()
                .mapToLong(this::resolveSpanDurationMs)
                .summaryStatistics();

        SpanEntity slowestSpan = spans.stream()
                .max(Comparator.comparingLong(this::resolveSpanDurationMs)
                        .thenComparing(SpanEntity::getSpanId, Comparator.nullsLast(String::compareTo)))
                .orElse(null);

        Map<String, Long> serviceExecutionTimeMs = spans.stream()
                .filter(span -> span.getServiceName() != null)
                .collect(Collectors.groupingBy(
                        SpanEntity::getServiceName,
                        LinkedHashMap::new,
                        Collectors.summingLong(this::resolveSpanDurationMs)
                ));

        Map<String, Long> serviceMaxSpanDurationMs = spans.stream()
                .filter(span -> span.getServiceName() != null)
                .collect(Collectors.groupingBy(
                        SpanEntity::getServiceName,
                        Collectors.collectingAndThen(
                                Collectors.mapping(this::resolveSpanDurationMs, Collectors.maxBy(Long::compareTo)),
                                opt -> opt.orElse(0L)
                        )
                ));

        String slowestService = serviceExecutionTimeMs.entrySet().stream()
                .max(Comparator.<Map.Entry<String, Long>>comparingLong(Map.Entry::getValue)
                        .thenComparingLong(entry -> serviceMaxSpanDurationMs.getOrDefault(entry.getKey(), 0L))
                        .thenComparing(Map.Entry::getKey))
                .map(Map.Entry::getKey)
                .orElse(null);

        Map<String, Double> spanPercentageBySpanId = new LinkedHashMap<>();
        for (SpanEntity span : spans) {
            if (span.getSpanId() != null) {
                long durationMs = resolveSpanDurationMs(span);
                double percentage = totalTraceDurationMs > 0
                        ? roundToTwoDecimals((durationMs * 100.0) / totalTraceDurationMs)
                        : 0.0;
                spanPercentageBySpanId.put(span.getSpanId(), percentage);
            }
        }

        return new ExecutionTimeMetrics(
                totalTraceDurationMs,
                roundToTwoDecimals(stats.getAverage()),
                stats.getMin(),
                stats.getMax(),
                slowestSpan,
                slowestService,
                serviceExecutionTimeMs,
                spanPercentageBySpanId
        );
    }

    /**
     * Resolve effective duration of a span in milliseconds, falling back to start/end delta if needed.
     */
    public long resolveSpanDurationMs(SpanEntity span) {
        if (span == null) {
            return 0L;
        }
        if (span.getDurationMs() != null) {
            return Math.max(0L, span.getDurationMs());
        }
        if (span.getStartTime() != null && span.getEndTime() != null) {
            return Math.max(0L, Duration.between(span.getStartTime(), span.getEndTime()).toMillis());
        }
        return 0L;
    }

    private long computeSpanWindowDurationMs(List<SpanEntity> spans) {
        Instant minStart = spans.stream()
                .map(SpanEntity::getStartTime)
                .filter(Objects::nonNull)
                .min(Instant::compareTo)
                .orElse(null);
        Instant maxEnd = spans.stream()
                .map(SpanEntity::getEndTime)
                .filter(Objects::nonNull)
                .max(Instant::compareTo)
                .orElse(null);

        if (minStart != null && maxEnd != null && !maxEnd.isBefore(minStart)) {
            return Duration.between(minStart, maxEnd).toMillis();
        }
        return 0L;
    }

    public static double roundToTwoDecimals(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0.0;
        }
        return Math.round(value * 100.0) / 100.0;
    }
}
