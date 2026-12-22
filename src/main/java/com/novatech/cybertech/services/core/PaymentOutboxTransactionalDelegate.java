package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.request.stripe.StripeWebhookEventDto;
import com.novatech.cybertech.entities.enums.PaymentOutboxEventType;

import java.util.UUID;

/**
 * Transactional inner half of {@link PaymentOutboxService}: each method is one transaction, on a
 * separate bean so that {@code PaymentOutboxServiceImp#process} can record a failure in a NEW
 * transaction once the one applying the row has rolled back (a self-invocation would bypass the
 * transactional proxy). Same split as {@link OrderPaymentConfirmationTransactionalDelegate}.
 */
public interface PaymentOutboxTransactionalDelegate {

    /** Inserts a PENDING row joining the caller's (webhook) transaction, which must exist. */
    UUID recordPendingWithinTransaction(PaymentOutboxEventType eventType, String stripeEventId, StripeWebhookEventDto stripeEvent);

    /** Inserts, in its own transaction, the SUCCEEDED backfill row of a captured payment. */
    UUID recordBackfillWithinTransaction(String orderUuid, String stripePaymentId);

    /**
     * Locks the row and, if still PENDING, applies it through
     * {@link OrderPaymentConfirmationTransactionalDelegate} and marks it DONE, in its own
     * transaction (the order change and DONE commit together).
     */
    void applyWithinTransaction(UUID outboxUuid);

    /** Records a failed attempt in its own transaction: backoff, or FAILED once the attempts cap is reached. */
    void recordFailureWithinTransaction(UUID outboxUuid, String reason);
}
