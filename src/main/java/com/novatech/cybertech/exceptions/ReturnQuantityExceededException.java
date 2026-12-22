package com.novatech.cybertech.exceptions;

/**
 * More units requested than ordered minus those already in the order's other (non-rejected) returns. Mapped to 409 {@code RETURN_QUANTITY_EXCEEDED}.
 */
public class ReturnQuantityExceededException extends RuntimeException {
    public ReturnQuantityExceededException(String message) {
        super(message);
    }

    public ReturnQuantityExceededException(String message, Throwable cause) {
        super(message, cause);
    }
}
