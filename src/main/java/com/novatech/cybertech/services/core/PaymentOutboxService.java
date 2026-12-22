package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.request.stripe.StripeWebhookEventDto;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.PaymentOutboxEntity;
import com.novatech.cybertech.entities.enums.PaymentOutboxEventType;

import java.util.UUID;

/**
 * Writes and applies {@link PaymentOutboxEntity} rows — the durable half of the Stripe webhook
 * flow: a payment outcome acknowledged to Stripe is recorded in the webhook transaction, then
 * applied to the order by the AFTER_COMMIT listener or, failing that, by
 * {@code PaymentOutboxRecoveryTasklet}. See {@code docs/payment-outbox.md}.
 */
public interface PaymentOutboxService {

    /**
     * Records a PENDING row for a handled Stripe event. MUST run inside the webhook transaction
     * (the row commits with the payment status change and the dedup ledger row, or not at all).
     *
     * @return the row uuid, carried by the published payment event
     */
    UUID recordPending(PaymentOutboxEventType eventType, String stripeEventId, StripeWebhookEventDto stripeEvent);

    /**
     * Applies a row to its order in one transaction (row locked, order change + DONE together).
     * Idempotent: a row already DONE / FAILED, or an order already advanced, changes nothing.
     * A failure is recorded on the row (attempts, lastError, backoff; FAILED at the cap), except
     * an optimistic-lock conflict, rethrown so that the caller can retry right away.
     */
    void process(UUID outboxUuid);

    /**
     * Recovery of an order left unpaid although its latest payment succeeded and no SUCCEEDED row
     * exists for it: records a backfill row for that payment and applies it like any other row.
     */
    void recoverCapturedPayment(PaymentEntity capturedPayment);
}
