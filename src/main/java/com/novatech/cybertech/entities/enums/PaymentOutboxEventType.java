package com.novatech.cybertech.entities.enums;

/**
 * Stripe payment outcome recorded in the {@code paymentOutboxTable} (see
 * {@code PaymentOutboxEntity}), one per handled webhook type.
 *
 * <ul>
 *   <li>{@link #SUCCEEDED} — {@code payment_intent.succeeded}: the order moves to PAID.</li>
 *   <li>{@link #FAILED} — {@code payment_intent.payment_failed}: held stock released, PAYMENT_FAILED.</li>
 *   <li>{@link #REFUNDED} — {@code charge.refunded}: REFUNDED once the net paid amount reaches 0.</li>
 * </ul>
 */
public enum PaymentOutboxEventType {
    SUCCEEDED,
    FAILED,
    REFUNDED
}
