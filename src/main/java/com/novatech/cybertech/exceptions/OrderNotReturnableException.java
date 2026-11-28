package com.novatech.cybertech.exceptions;

/**
 * A return was requested for an order that is not {@code DELIVERED}. Mapped to 409 {@code ORDER_NOT_RETURNABLE}.
 */
public class OrderNotReturnableException extends RuntimeException {
    public OrderNotReturnableException(String message) {
        super(message);
    }

    public OrderNotReturnableException(String message, Throwable cause) {
        super(message, cause);
    }
}
