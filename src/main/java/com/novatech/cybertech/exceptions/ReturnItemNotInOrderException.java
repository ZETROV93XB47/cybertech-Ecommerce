package com.novatech.cybertech.exceptions;

/**
 * A return line references an order line that is not part of the order. Mapped to 400 {@code RETURN_ITEM_NOT_IN_ORDER}.
 */
public class ReturnItemNotInOrderException extends RuntimeException {
    public ReturnItemNotInOrderException(String message) {
        super(message);
    }

    public ReturnItemNotInOrderException(String message, Throwable cause) {
        super(message, cause);
    }
}
