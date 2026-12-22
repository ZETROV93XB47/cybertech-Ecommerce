package com.novatech.cybertech.services.core;

/**
 * Stripe's {@code refund.failed}: a refund Stripe had accepted (often already {@code succeeded})
 * that the customer's bank refused later, typically a closed or expired card. The money is back
 * on the Stripe balance; the customer still has to be refunded (see {@code docs/returns.md},
 * "Remboursement refusé par la banque").
 */
public interface RefundFailureService {

    /**
     * In the webhook transaction: the REFUND row {@code stripeRefundId} becomes {@code FAILED}
     * (order locked first). A refund of a return reopens the return
     * ({@link ReturnRefundTransactionalDelegate#reopenFailedRefundWithinTransaction}); any other
     * refund (cancelled or reduced order) only raises an admin alert. A refund already rejected is
     * left alone (late or duplicate event).
     *
     * @param failureReason Stripe's {@code failure_reason} ({@code expired_or_canceled_card}, ...), may be null
     * @return {@code false} when no REFUND row has this id: the refund was not created by this application
     */
    boolean handleRefundFailed(String stripeRefundId, String failureReason, String stripeEventId);
}
