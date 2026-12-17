package com.novatech.cybertech.exceptions;

/**
 * A loyalty reward was requested together with a discount campaign: the two are never combined (400).
 */
public class LoyaltyRewardNotCombinableException extends RuntimeException {
    public LoyaltyRewardNotCombinableException(final String message) {
        super(message);
    }

    public LoyaltyRewardNotCombinableException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
