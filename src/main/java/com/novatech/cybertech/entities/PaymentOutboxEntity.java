package com.novatech.cybertech.entities;

import com.novatech.cybertech.entities.enums.OutboxStatus;
import com.novatech.cybertech.entities.enums.PaymentOutboxEventType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.time.LocalDateTime;

/**
 * Durable record of a Stripe payment outcome still to be applied to its order (transactional
 * outbox).
 *
 * <p>Written by {@code PaymentWebhookServiceImp} in the SAME transaction as the payment status
 * change and the dedup ledger row, so once Stripe gets its 200 the outcome can no longer be lost:
 * the AFTER_COMMIT listener applies it right away (fast path) and marks it {@link OutboxStatus#DONE}
 * in the same transaction as the order change; if that never happens (JVM crash, async executor
 * rejection, exception), {@code PaymentOutboxRecoveryTasklet} applies it later.
 *
 * <p>Carries only what {@code OrderPaymentConfirmationTransactionalDelegate} reads from the
 * webhook: the order uuid metadata and the Stripe object id. See {@code docs/payment-outbox.md}.
 */
@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "paymentOutboxTable",
        uniqueConstraints = @UniqueConstraint(name = "uk_payment_outbox_stripe_event_id", columnNames = "stripeEventId"),
        indexes = {
                @Index(name = "idx_payment_outbox_status_next_attempt", columnList = "status, nextAttemptAt"),
                @Index(name = "idx_payment_outbox_stripe_object", columnList = "stripeObjectId, eventType")
        })
@ToString(callSuper = true)
public class PaymentOutboxEntity extends BaseEntity<Long> {

    @Enumerated(EnumType.STRING)
    @Column(name = "eventType", nullable = false, updatable = false, length = 16)
    private PaymentOutboxEventType eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private OutboxStatus status;

    /** Stripe event id ({@code evt_...}), or {@code backfill_<pi_...>} for a recovered stuck order. */
    @Column(name = "stripeEventId", nullable = false, updatable = false, length = 128)
    private String stripeEventId;

    /** {@code data.object.id} of the event: {@code pi_...} (payment_intent.*) or {@code ch_...} (charge.refunded). */
    @Column(name = "stripeObjectId", updatable = false, length = 128)
    private String stripeObjectId;

    /** Raw {@code metadata.order_uuid} of the event (validated when the row is applied). */
    @Column(name = "orderUuid", updatable = false, length = 64)
    private String orderUuid;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "lastError", length = 1000)
    private String lastError;

    /** Earliest time the recovery job may pick the row up (grace delay, then backoff after a failure). */
    @Column(name = "nextAttemptAt", nullable = false)
    private LocalDateTime nextAttemptAt;

    /** When the row was applied (DONE). */
    @Column(name = "processedAt")
    private LocalDateTime processedAt;
}
