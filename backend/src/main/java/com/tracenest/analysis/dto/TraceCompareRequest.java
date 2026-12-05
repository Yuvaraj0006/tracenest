package com.tracenest.analysis.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * TraceCompareRequest – Request payload for comparing two distributed traces.
 */
public record TraceCompareRequest(
        @NotBlank(message = "traceA must not be blank")
        @Size(max = 64, message = "traceA must not exceed 64 characters")
        String traceA,

        @NotBlank(message = "traceB must not be blank")
        @Size(max = 64, message = "traceB must not exceed 64 characters")
        String traceB
) {
}
