package com.novatech.cybertech.services.core;

import java.util.UUID;

/**
 * Stripe refund of the accepted returns. The refund is requested after the settlement committed
 * ({@code ReturnRefundListener}, AFTER_COMMIT of {@code ReturnAcceptedEvent}); a request that
 * failed is retried by {@code RetryReturnRefundsTasklet} with the same idempotency key, so Stripe
 * never refunds twice. The return becomes {@code REFUNDED} on the {@code charge.refunded} webhook
 * ({@code OrderPaymentConfirmationTransactionalDelegateImp#handleRefundWithinTransaction}).
 */
public interface ReturnRefundService {

    /**
     * Requests the refund of the {@code ACCEPTED} return {@code returnUuid}. Never throws: a
     * failure is recorded on the return (attempts, last error) for the retry job.
     *
     * @return {@code true} when Stripe accepted the refund
     */
    boolean requestRefund(UUID returnUuid);

    /**
     * Marks refunded the accepted returns of {@code orderUuid} whose refund Stripe reported
     * succeeded but whose {@code charge.refunded} never arrived. Never throws.
     *
     * @return the number of returns marked refunded
     */
    int confirmSucceededRefunds(UUID orderUuid);
}
