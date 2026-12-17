package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.constants.CyberTechAppConstants;
import com.novatech.cybertech.dto.request.stripe.PaymentIntentPayload;
import com.novatech.cybertech.dto.request.stripe.StripeWebhookEventDto;
import com.novatech.cybertech.entities.PaymentOutboxEntity;
import com.novatech.cybertech.entities.enums.OutboxStatus;
import com.novatech.cybertech.entities.enums.PaymentOutboxEventType;
import com.novatech.cybertech.events.PaymentFailedEvent;
import com.novatech.cybertech.events.PaymentRefundedEvent;
import com.novatech.cybertech.events.PaymentSucceededEvent;
import com.novatech.cybertech.repositories.PaymentOutboxRepository;
import com.novatech.cybertech.services.core.OrderPaymentConfirmationTransactionalDelegate;
import com.novatech.cybertech.services.core.PaymentOutboxTransactionalDelegate;
import com.novatech.cybertech.utils.OrderPaymentUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * See {@link PaymentOutboxTransactionalDelegate}.
 *
 * <p>A row is applied through the SAME {@link OrderPaymentConfirmationTransactionalDelegate}
 * methods as before the outbox (they join this transaction), so their state guards keep a replay
 * harmless: an order no longer awaiting its payment ignores a success / failure, an order already
 * refunded (or never paid) ignores a refund. On top of that, the row lock + PENDING check make sure
 * that the listener and the recovery job never both apply the same row.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentOutboxTransactionalDelegateImp implements PaymentOutboxTransactionalDelegate {

    /** stripeEventId of a backfill row: this prefix + the PaymentIntent id (unique per payment row). */
    static final String BACKFILL_EVENT_ID_PREFIX = "backfill_";
    private static final int MAX_ERROR_LEN = 1000;
    private static final int MAX_BACKOFF_SHIFT = 20;

    private final PaymentOutboxRepository outboxRepository;
    private final OrderPaymentConfirmationTransactionalDelegate paymentConfirmationDelegate;

    /** Time left to the AFTER_COMMIT listener (fast path) before the recovery job may pick a new row up. */
    @Value("${cybertech.payment.outbox.grace-delay:1m}")
    private Duration graceDelay;

    @Value("${cybertech.payment.outbox.max-attempts:10}")
    private int maxAttempts;

    /** Delay before the 2nd attempt, doubled at each failure up to {@link #maxRetryBackoff}. */
    @Value("${cybertech.payment.outbox.retry-backoff:1m}")
    private Duration retryBackoff;

    @Value("${cybertech.payment.outbox.max-retry-backoff:1h}")
    private Duration maxRetryBackoff;

    @Override
    @Transactional(propagation = Propagation.MANDATORY) // JOIN the webhook TX (co-commit)
    public UUID recordPendingWithinTransaction(final PaymentOutboxEventType eventType, final String stripeEventId,
                                               final StripeWebhookEventDto stripeEvent) {
        return save(eventType, stripeEventId,
                OrderPaymentUtils.extractPaymentIntentId(stripeEvent),
                OrderPaymentUtils.extractMetadata(stripeEvent, CyberTechAppConstants.STRIPE_METADATA_ORDER_UUID));
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID recordBackfillWithinTransaction(final String orderUuid, final String stripePaymentId) {
        return save(PaymentOutboxEventType.SUCCEEDED, BACKFILL_EVENT_ID_PREFIX + stripePaymentId, stripePaymentId, orderUuid);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void applyWithinTransaction(final UUID outboxUuid) {
        final PaymentOutboxEntity row = outboxRepository.lockByUuid(outboxUuid).orElse(null);
        if (row == null) {
            log.warn("Payment outbox row {} not found — nothing to apply", outboxUuid);
            return;
        }
        if (row.getStatus() != OutboxStatus.PENDING) {
            log.info("Payment outbox row {} ({}) is already {} — not applied again", outboxUuid, row.getEventType(), row.getStatus());
            return;
        }

        final StripeWebhookEventDto stripeEvent = toStripeEvent(row);
        switch (row.getEventType()) {
            case SUCCEEDED -> paymentConfirmationDelegate.handlePaymentSuccessWithinTransaction(new PaymentSucceededEvent(stripeEvent));
            case FAILED -> paymentConfirmationDelegate.handlePaymentFailedWithinTransaction(new PaymentFailedEvent(stripeEvent));
            case REFUNDED -> paymentConfirmationDelegate.handleRefundWithinTransaction(new PaymentRefundedEvent(stripeEvent));
        }

        row.setStatus(OutboxStatus.DONE);
        row.setProcessedAt(LocalDateTime.now());
        outboxRepository.save(row);
        log.info("Payment outbox row {} ({}, order {}) applied", outboxUuid, row.getEventType(), row.getOrderUuid());
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailureWithinTransaction(final UUID outboxUuid, final String reason) {
        outboxRepository.lockByUuid(outboxUuid)
                .filter(row -> row.getStatus() == OutboxStatus.PENDING)
                .ifPresent(row -> {
                    row.setAttempts(row.getAttempts() + 1);
                    row.setLastError(truncate(reason));
                    if (row.getAttempts() >= maxAttempts) {
                        row.setStatus(OutboxStatus.FAILED);
                        log.error("Payment outbox row {} ({}, order {}, stripe object {}) gave up after {} attempts — manual reconciliation required: {}",
                                row.getUuid(), row.getEventType(), row.getOrderUuid(), row.getStripeObjectId(), row.getAttempts(), row.getLastError());
                    } else {
                        row.setNextAttemptAt(LocalDateTime.now().plus(backoff(row.getAttempts())));
                        log.warn("Payment outbox row {} ({}) failed, attempt {} — retried from {}",
                                row.getUuid(), row.getEventType(), row.getAttempts(), row.getNextAttemptAt());
                    }
                    outboxRepository.save(row);
                });
    }

    private UUID save(final PaymentOutboxEventType eventType, final String stripeEventId, final String stripeObjectId, final String orderUuid) {
        final PaymentOutboxEntity row = PaymentOutboxEntity.builder()
                .eventType(eventType)
                .status(OutboxStatus.PENDING)
                .stripeEventId(stripeEventId)
                .stripeObjectId(stripeObjectId)
                .orderUuid(orderUuid)
                .attempts(0)
                .nextAttemptAt(LocalDateTime.now().plus(graceDelay))
                .build();
        return outboxRepository.save(row).getUuid();
    }

    /** retryBackoff * 2^(attempts - 1), capped at maxRetryBackoff. */
    private Duration backoff(final int attempts) {
        final Duration backoff = retryBackoff.multipliedBy(1L << Math.min(attempts - 1, MAX_BACKOFF_SHIFT));
        return backoff.compareTo(maxRetryBackoff) > 0 ? maxRetryBackoff : backoff;
    }

    /** The minimal webhook DTO the confirmation delegate reads: data.object.id and metadata.order_uuid. */
    private static StripeWebhookEventDto toStripeEvent(final PaymentOutboxEntity row) {
        final Map<String, String> metadata = new HashMap<>();
        metadata.put(CyberTechAppConstants.STRIPE_METADATA_ORDER_UUID, row.getOrderUuid());
        final PaymentIntentPayload payload = new PaymentIntentPayload();
        payload.setId(row.getStripeObjectId());
        payload.setMetadata(metadata);
        final StripeWebhookEventDto.DataPayload data = new StripeWebhookEventDto.DataPayload();
        data.setPaymentIntentPayload(payload);
        final StripeWebhookEventDto stripeEvent = new StripeWebhookEventDto();
        stripeEvent.setId(row.getStripeEventId());
        stripeEvent.setData(data);
        return stripeEvent;
    }

    private static String truncate(final String s) {
        if (s == null) {
            return null;
        }
        return s.length() <= MAX_ERROR_LEN ? s : s.substring(0, MAX_ERROR_LEN);
    }
}
