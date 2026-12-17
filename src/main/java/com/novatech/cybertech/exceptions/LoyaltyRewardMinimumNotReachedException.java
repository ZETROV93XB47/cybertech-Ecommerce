package com.novatech.cybertech.exceptions;

/**
 * The products subtotal is below the minimum the loyalty reward requires (409).
 */
public class LoyaltyRewardMinimumNotReachedException extends RuntimeException {
    public LoyaltyRewardMinimumNotReachedException(final String message) {
        super(message);
    }

    public LoyaltyRewardMinimumNotReachedException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
