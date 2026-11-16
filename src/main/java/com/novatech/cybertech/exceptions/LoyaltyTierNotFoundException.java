package com.novatech.cybertech.exceptions;

/**
 * No active loyalty tier has this key (404).
 */
public class LoyaltyTierNotFoundException extends RuntimeException {
    public LoyaltyTierNotFoundException(final String message) {
        super(message);
    }

    public LoyaltyTierNotFoundException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
