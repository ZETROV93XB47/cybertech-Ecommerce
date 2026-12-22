package com.novatech.cybertech.exceptions;

/**
 * The return is not in a status that allows this action (e.g. approving a rejected return). Mapped to 409 {@code INVALID_RETURN_STATUS_TRANSITION}.
 */
public class InvalidReturnStatusTransitionException extends RuntimeException {
    public InvalidReturnStatusTransitionException(String message) {
        super(message);
    }

    public InvalidReturnStatusTransitionException(String message, Throwable cause) {
        super(message, cause);
    }
}
