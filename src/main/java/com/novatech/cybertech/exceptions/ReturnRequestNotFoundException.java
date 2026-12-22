package com.novatech.cybertech.exceptions;

/**
 * No return request with this UUID for the caller (or at all). Mapped to 404 {@code RETURN_REQUEST_NOT_FOUND}.
 */
public class ReturnRequestNotFoundException extends RuntimeException {
    public ReturnRequestNotFoundException(String message) {
        super(message);
    }

    public ReturnRequestNotFoundException(String message, Throwable cause) {
        super(message, cause);
    }
}
