package com.tracenest.criticalpath.model;

import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * SpanGraphNode – Graph vertex representing a single SpanEntity inside the execution DAG.
 */
@Getter
@Setter
public class SpanGraphNode {

    private final String nodeKey;
    private final String spanId;
    private final String parentSpanId;
    private final String serviceName;
    private final String operationName;
    private final Instant rawStartTime;
    private final Instant rawEndTime;
    private final Long rawDurationMs;
    private final String status;

    private Instant effectiveStartTime;
    private Instant effectiveEndTime;
    private long effectiveStartMs;
    private long effectiveEndMs;
    private long effectiveDurationMs;

    private boolean validTimestamps = true;
    private boolean validDuration = true;
    private boolean duplicate;
    private boolean orphan;
    private boolean inCycle;

    private ExecutionMode executionMode = ExecutionMode.SEQUENTIAL;
    private final List<String> parallelWithSpanIds = new ArrayList<>();
    private final List<SpanGraphNode> children = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    public SpanGraphNode(
            String nodeKey,
            String spanId,
            String parentSpanId,
            String serviceName,
            String operationName,
            Instant rawStartTime,
            Instant rawEndTime,
            Long rawDurationMs,
            String status
    ) {
        this.nodeKey = nodeKey;
        this.spanId = spanId;
        this.parentSpanId = parentSpanId;
        this.serviceName = serviceName;
        this.operationName = operationName;
        this.rawStartTime = rawStartTime;
        this.rawEndTime = rawEndTime;
        this.rawDurationMs = rawDurationMs;
        this.status = status;
    }

    public void addChild(SpanGraphNode child) {
        if (child != null) {
            children.add(child);
        }
    }

    public void addWarning(String warning) {
        if (warning != null && !warning.isBlank()) {
            warnings.add(warning);
        }
    }

    public List<SpanGraphNode> getChildren() {
        return Collections.unmodifiableList(children);
    }

    public void sortChildren(java.util.Comparator<SpanGraphNode> comparator) {
        children.sort(comparator);
    }

    public void replaceChildren(List<SpanGraphNode> updatedChildren) {
        children.clear();
        if (updatedChildren != null) {
            children.addAll(updatedChildren);
        }
    }
}
