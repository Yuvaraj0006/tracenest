package com.tracenest.criticalpath.model;

/**
 * ExecutionMode – Describes how a span executed relative to sibling spans.
 */
public enum ExecutionMode {
    ROOT,
    SEQUENTIAL,
    PARALLEL
}
