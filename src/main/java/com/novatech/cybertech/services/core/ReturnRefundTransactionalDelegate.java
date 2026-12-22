package com.novatech.cybertech.services.core;

import com.novatech.cybertech.entities.OrderEntity;

import java.util.UUID;

/**
 * Transactional units of work of the refund of an accepted return (see {@link ReturnRefundService}
 * for who calls them). The request methods run in their own transaction ({@code REQUIRES_NEW}):
 * they are called after the settlement committed (AFTER_COMMIT listener) or by the retry job.
 */
public interface ReturnRefundTransactionalDelegate {

    /**
     * Requests the Stripe refund of an {@code ACCEPTED} return not requested yet, under the keys
     * of {@code ReturnRefundUtils} (spread over the captured payments, latest first, like
     * {@code updateOrder} does). The return row is locked first: a concurrent request of the same
     * return waits and then finds it requested.
     *
     * @return {@code true} when Stripe accepted every part ({@code refundRequestedAt} set);
     * {@code false} when there was nothing to do, or a part was rejected (attempt recorded)
     * @throws RuntimeException when the payment processor could not be called: the transaction
     *                          rolls back, the caller records the failure with {@link #recordFailureWithinTransaction}
     */
    boolean requestWithinTransaction(UUID returnUuid);

    /**
     * Admin retry (returns 3/3): gives a refund the retries gave up on (or still retrying) a new
     * series of attempts ({@code refundAttempts = 0}, last error kept until the next request).
     *
     * @throws com.novatech.cybertech.exceptions.ReturnRequestNotFoundException         unknown return
     * @throws com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException not an {@code ACCEPTED}
     *                                                                                  card return whose refund is still to request
     */
    void resetAttemptsWithinTransaction(UUID returnUuid);

    /**
     * Admin settlement outside Stripe (returns 3/3): an {@code ACCEPTED} card return whose refund
     * Stripe never accepted becomes {@code REFUNDED} with {@code note} ({@code manualRefundNote}),
     * order {@code returnedAmount} increased, order {@code RETURNED} on a total return,
     * {@code ReturnRefundedEvent}. Order locked first, then the return (same order as the
     * settlement and the webhook), so a concurrent Stripe confirmation cannot settle it twice.
     *
     * @throws com.novatech.cybertech.exceptions.ReturnRequestNotFoundException         unknown return
     * @throws com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException not {@code ACCEPTED}, or
     *                                                                                  Stripe already accepted the refund (wait for it)
     */
    void markRefundedManuallyWithinTransaction(UUID returnUuid, String note);

    /**
     * {@code refund.failed} of a refund of the return {@code returnUuid}, in the webhook transaction
     * ({@code REQUIRED}, {@code order} already locked, the failed REFUND row already {@code FAILED}):
     * the return is open again, {@code ACCEPTED} with its refund to request
     * ({@code refundRequestedAt = null}), not retried on its own ({@code refundAttempts} at the
     * maximum), next keys in a new series ({@code refundGeneration + 1}). A return already
     * {@code REFUNDED} is reopened first (order {@code returnedAmount} decreased, order back to
     * {@code DELIVERED} for a total return). Publishes {@code ReturnRefundFailedEvent} (customer)
     * and an {@code AdminAlertEvent}.
     *
     * @return {@code false} when the return is unknown, settled by hand or in another status (nothing changed)
     */
    boolean reopenFailedRefundWithinTransaction(OrderEntity order, UUID returnUuid, String failureReason);

    /**
     * Counts a failed refund request on the return ({@code refundAttempts + 1}, {@code refundLastError});
     * ERROR log and {@code AdminAlertEvent} ({@code RETURN_REFUND_ABANDONED}) at the last attempt.
     */
    void recordFailureWithinTransaction(UUID returnUuid, String error);

    /**
     * {@code charge.refunded} of a delivered order, in the payment-outbox transaction
     * ({@code REQUIRED}): every {@code ACCEPTED} return of {@code order} whose refund Stripe accepted
     * in full becomes {@code REFUNDED} ({@code refundedAt}, order {@code returnedAmount} increased,
     * {@code ReturnRefundedEvent}); the order becomes {@code RETURNED} when one of them is a total
     * return, and stays {@code DELIVERED} otherwise.
     *
     * @return the number of returns marked refunded (0: the refund was not one of a return)
     */
    int confirmRefundsWithinTransaction(OrderEntity order);

    /**
     * Fallback of {@link #confirmRefundsWithinTransaction} for a {@code charge.refunded} that never
     * arrived: same, in a new transaction with the order locked, but only for returns whose refund
     * rows Stripe reported {@code SUCCESS} (a pending one keeps waiting for its webhook).
     *
     * @return the number of returns marked refunded
     */
    int confirmSucceededRefundsWithinTransaction(UUID orderUuid);
}
