package com.tracenest.alert.dto;

import com.tracenest.alert.model.AlertConditionType;
import com.tracenest.alert.model.AlertSeverity;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * AlertRuleCreateRequest – Request payload for creating a configurable alert rule.
 */
public record AlertRuleCreateRequest(
        @NotBlank(message = "Rule name must not be blank")
        @Size(min = 2, max = 120, message = "Rule name must be between 2 and 120 characters")
        String ruleName,

        @Size(max = 500, message = "Description must not exceed 500 characters")
        String description,

        @NotNull(message = "Condition type is required")
        AlertConditionType conditionType,

        @Size(max = 100, message = "Target service name must not exceed 100 characters")
        String targetServiceName,

        Double thresholdValue,

        @Min(value = 10, message = "Evaluation interval must be at least 10 seconds")
        @Max(value = 86400, message = "Evaluation interval must not exceed 86400 seconds")
        Integer evaluationIntervalSeconds,

        @Min(value = 0, message = "Cooldown period must be zero or positive")
        @Max(value = 86400, message = "Cooldown period must not exceed 86400 seconds")
        Integer cooldownSeconds,

        @NotNull(message = "Severity is required")
        AlertSeverity severity,

        Boolean enabled
) {
}
