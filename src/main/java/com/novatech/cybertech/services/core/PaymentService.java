package com.novatech.cybertech.services.core;

import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.enums.PaymentType;
import com.novatech.cybertech.entities.valueObjects.Money;

public interface PaymentService {
    PaymentEntity processPayment(OrderEntity order, PaymentType paymentType, Money amount, String idempotencyKey);
    PaymentEntity refund(OrderEntity order, PaymentType paymentType, Money amount, String idempotencyKey);

    /**
     * Refunds {@code amount} of {@code capturedPayment} under a key chosen by the caller, used both
     * as the refund row's {@code idempotencyKey} and as the Stripe idempotency key (product
     * returns: {@code return-<returnUuid>}, see {@code ReturnRefundUtils}). Calling it again with
     * the same key:
     * <ul>
     *     <li>refund already accepted by Stripe ({@code SUCCESS} / {@code PROCESSING}): returns that
     *     row, Stripe is not called;</li>
     *     <li>refund rejected ({@code FAILED} / {@code CANCELED}): the same row is sent again with
     *     the same key.</li>
     * </ul>
     * A Stripe call that throws rolls the row back with the caller's transaction, so a retry
     * inserts it again under the same key.
     */
    PaymentEntity refundWithIdempotencyKey(OrderEntity order, PaymentEntity capturedPayment, Money amount, String refundIdempotencyKey);
}
