package com.novatech.cybertech.exceptions;

/**
 * The customer's available loyalty points do not cover the reward's cost (409).
 */
public class InsufficientLoyaltyPointsException extends RuntimeException {
    public InsufficientLoyaltyPointsException(final String message) {
        super(message);
    }

    public InsufficientLoyaltyPointsException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
