package com.novatech.cybertech.exceptions;

/**
 * A return was requested after {@code cybertech.returns.window} since delivery. Mapped to 409 {@code RETURN_WINDOW_EXPIRED}.
 */
public class ReturnWindowExpiredException extends RuntimeException {
    public ReturnWindowExpiredException(String message) {
        super(message);
    }

    public ReturnWindowExpiredException(String message, Throwable cause) {
        super(message, cause);
    }
}
