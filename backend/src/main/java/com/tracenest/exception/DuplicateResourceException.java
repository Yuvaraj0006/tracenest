package com.tracenest.exception;

/**
 * DuplicateResourceException – Thrown when attempting to create or update a resource
 * with an identifier or unique attribute that already exists.
 */
public class DuplicateResourceException extends RuntimeException {
    public DuplicateResourceException(String message) {
        super(message);
    }
}
