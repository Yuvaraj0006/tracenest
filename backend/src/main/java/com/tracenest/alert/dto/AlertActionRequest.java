package com.tracenest.alert.dto;

import jakarta.validation.constraints.Size;

/**
 * AlertActionRequest – Optional payload providing actor or resolution context when
 * acknowledging or resolving an alert.
 */
public record AlertActionRequest(
        @Size(max = 100, message = "Actor name must not exceed 100 characters")
        String actor,

        @Size(max = 500, message = "Note must not exceed 500 characters")
        String note
) {
}
