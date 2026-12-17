package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.request.stripe.StripeWebhookEventDto;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.enums.PaymentOutboxEventType;
import com.novatech.cybertech.services.core.PaymentOutboxService;
import com.novatech.cybertech.services.core.PaymentOutboxTransactionalDelegate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * See {@link PaymentOutboxService}. Not transactional itself: every unit of work is one
 * transaction of {@link PaymentOutboxTransactionalDelegate}, so a failed application has rolled
 * back cleanly before the failure is recorded.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentOutboxServiceImp implements PaymentOutboxService {

    private final PaymentOutboxTransactionalDelegate outboxDelegate;

    @Override
    public UUID recordPending(final PaymentOutboxEventType eventType, final String stripeEventId, final StripeWebhookEventDto stripeEvent) {
        return outboxDelegate.recordPendingWithinTransaction(eventType, stripeEventId, stripeEvent);
    }

    @Override
    public void process(final UUID outboxUuid) {
        try {
            outboxDelegate.applyWithinTransaction(outboxUuid);
        } catch (OptimisticLockingFailureException e) {
            // Concurrent cancelOrder/updateOrder on the same order: the listener's @Retryable
            // retries within milliseconds, the recovery job on its next run. Not an attempt.
            throw e;
        } catch (RuntimeException e) {
            log.warn("Payment outbox row {} could not be applied: {}", outboxUuid, e.getMessage(), e);
            outboxDelegate.recordFailureWithinTransaction(outboxUuid, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    @Override
    public void recoverCapturedPayment(final PaymentEntity capturedPayment) {
        final UUID orderUuid = capturedPayment.getOrderEntity().getUuid();
        log.warn("Order {} is still {} although its latest payment {} succeeded and no payment outcome was recorded for it — recovering it through the payment outbox",
                orderUuid, capturedPayment.getOrderEntity().getStatus(), capturedPayment.getStripePaymentID());
        process(outboxDelegate.recordBackfillWithinTransaction(orderUuid.toString(), capturedPayment.getStripePaymentID()));
    }
}
