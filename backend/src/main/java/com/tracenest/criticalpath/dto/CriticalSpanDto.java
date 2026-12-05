package com.tracenest.criticalpath.dto;

import com.tracenest.criticalpath.model.CriticalSpanContribution;
import com.tracenest.criticalpath.model.ExecutionMode;
import com.tracenest.criticalpath.model.SpanGraphNode;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * CriticalSpanDto – API representation of a span positioned on the trace critical path.
 */
public record CriticalSpanDto(
        String spanId,
        String parentSpanId,
        String serviceName,
        String operationName,
        Instant startTime,
        Instant endTime,
        long totalSpanDurationMs,
        long criticalContributionMs,
        double contributionPercentage,
        ExecutionMode executionMode,
        int depth,
        boolean orphan,
        List<String> parallelWithSpanIds
) {
    public CriticalSpanDto {
        parallelWithSpanIds = parallelWithSpanIds != null
                ? Collections.unmodifiableList(parallelWithSpanIds)
                : Collections.emptyList();
    }

    public static CriticalSpanDto fromContribution(CriticalSpanContribution contribution) {
        SpanGraphNode node = contribution.node();
        return new CriticalSpanDto(
                node.getSpanId(),
                node.getParentSpanId(),
                node.getServiceName(),
                node.getOperationName(),
                node.getEffectiveStartTime(),
                node.getEffectiveEndTime(),
                node.getEffectiveDurationMs(),
                contribution.criticalContributionMs(),
                contribution.contributionPercentage(),
                node.getExecutionMode(),
                contribution.depth(),
                node.isOrphan(),
                node.getParallelWithSpanIds()
        );
    }
}
