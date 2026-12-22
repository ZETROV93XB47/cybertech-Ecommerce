package com.novatech.cybertech.exceptions;

/**
 * The customer has already used this discount campaign as many times as its
 * {@code maxUsesPerUser} allows (409).
 */
public class DiscountUsageLimitReachedException extends RuntimeException {
    public DiscountUsageLimitReachedException(final String message) {
        super(message);
    }

    public DiscountUsageLimitReachedException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
