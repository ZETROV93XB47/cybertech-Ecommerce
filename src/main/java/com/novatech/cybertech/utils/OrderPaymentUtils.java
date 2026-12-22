package com.novatech.cybertech.utils;

import com.novatech.cybertech.dto.request.stripe.StripeWebhookEventDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.entities.enums.TransactionType;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Single source of truth for "how much has this order actually been paid / refunded", shared by
 * {@code updateOrder} (price difference), {@code cancelOrder} (remaining refundable per payment),
 * the {@code charge.refunded} webhook (partial vs full refund) and the order mapper
 * ({@code refundedAmount}). These used to be copy-pasted with slightly different rules.
 *
 * <p>Accounting rules:
 * <ul>
 *   <li>A PAYMENT counts once it is {@code SUCCESS}. Its row is never downgraded by a refund —
 *       refunds are tracked by their own REFUND rows.</li>
 *   <li>A REFUND counts once Stripe has accepted it: {@code SUCCESS} or {@code PROCESSING}
 *       (Stripe's {@code pending}, typical of some card networks). Stripe itself already deducts a
 *       pending refund from what is still refundable on the charge, so not counting it here made
 *       a later refund request exceed Stripe's ceiling and get rejected.</li>
 *   <li>A payment/refund is rejected when {@code FAILED} or {@code CANCELED}; {@code PROCESSING}
 *       is NOT a rejection — the webhook settles it.</li>
 * </ul>
 */
public final class OrderPaymentUtils {

    private OrderPaymentUtils() {
    }

    /** {@code true} for a REFUND row Stripe has accepted (succeeded or still pending). */
    public static boolean isEffectiveRefund(final PaymentEntity attempt) {
        return attempt.getTransactionType() == TransactionType.REFUND && (attempt.getStatus() == PaymentAttemptStatus.SUCCESS || attempt.getStatus() == PaymentAttemptStatus.PROCESSING);
    }

    /** {@code true} for a PAYMENT row whose money was actually captured. */
    public static boolean isCapturedPayment(final PaymentEntity attempt) {
        return attempt.getTransactionType() == TransactionType.PAYMENT && attempt.getStatus() == PaymentAttemptStatus.SUCCESS;
    }

    /** {@code true} when Stripe definitively refused the payment or refund (card declined, refund failed). */
    public static boolean isRejected(final PaymentEntity attempt) {
        return attempt.getStatus() == PaymentAttemptStatus.FAILED || attempt.getStatus() == PaymentAttemptStatus.CANCELED;
    }

    /** Captured payments minus effective refunds on {@code order}. */
    public static BigDecimal netPaidAmount(final OrderEntity order) {
        return attemptsOf(order).stream()
                .filter(p -> isCapturedPayment(p) || isEffectiveRefund(p))
                .map(p -> p.getTransactionType() == TransactionType.REFUND ? p.getAmount().getAmount().negate() : p.getAmount().getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Store credit applied to {@code order} (net of what was given back), 0 without. */
    public static BigDecimal storeCreditOf(final OrderEntity order) {
        return order.getStoreCreditAmount() == null ? BigDecimal.ZERO : order.getStoreCreditAmount();
    }

    /** What the card must pay for {@code order}: its total minus the store credit applied. */
    public static BigDecimal cardAmountDue(final OrderEntity order) {
        return order.getTotalAmount().getAmount().subtract(storeCreditOf(order));
    }

    /**
     * Everything still paid on {@code order}: card ({@link #netPaidAmount}) plus store credit. A
     * reduced order whose card part was refunded in full is still paid by its store credit.
     */
    public static BigDecimal netPaidIncludingStoreCredit(final OrderEntity order) {
        return netPaidAmount(order).add(storeCreditOf(order));
    }

    /** Sum of effective refunds on {@code order}. */
    public static BigDecimal refundedAmount(final OrderEntity order) {
        return attemptsOf(order).stream()
                .filter(OrderPaymentUtils::isEffectiveRefund)
                .map(p -> p.getAmount().getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * What is still refundable on {@code payment}: its amount minus every effective refund linked
     * to it via {@link PaymentEntity#getOriginalPayment()}.
     */
    public static BigDecimal remainingRefundable(final OrderEntity order, final PaymentEntity payment) {
        final BigDecimal alreadyRefunded = attemptsOf(order).stream()
                .filter(OrderPaymentUtils::isEffectiveRefund)
                .filter(r -> r.getOriginalPayment() != null && Objects.equals(payment.getId(), r.getOriginalPayment().getId()))
                .map(r -> r.getAmount().getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return payment.getAmount().getAmount().subtract(alreadyRefunded);
    }

    /**
     * The order's most recent PAYMENT attempt (latest {@code createdAt}, then highest id): the one
     * whose outcome the order status must reflect. A retry or an {@code updateOrder} complement
     * supersedes every earlier attempt.
     */
    public static Optional<PaymentEntity> latestPaymentAttempt(final OrderEntity order) {
        return attemptsOf(order).stream()
                .filter(p -> p.getTransactionType() == TransactionType.PAYMENT)
                .max(Comparator.comparing(PaymentEntity::getCreatedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(PaymentEntity::getId, Comparator.nullsFirst(Comparator.naturalOrder())));
    }

    // @SuperBuilder ignores OrderEntity's field initializer, so a freshly-built order can carry a
    // null collection rather than an empty one.
    private static List<PaymentEntity> attemptsOf(final OrderEntity order) {
        return Optional.ofNullable(order.getPaymentAttempts()).orElse(List.of());
    }

    /**
     * Safely reads one metadata entry off a Stripe webhook event DTO, tolerating a null {@code dto},
     * {@code data}, {@code data.object} or {@code metadata} at any step — {@link StripeWebhookEventDto}
     * is Jackson-deserialized straight from the raw webhook body with no non-null guarantee at any
     * level (a malformed/replayed/future-shape event, or {@code charge.refunded} deserializing a
     * Charge payload into this PaymentIntent-shaped DTO, can leave any of these null). Shared by
     * {@link com.novatech.cybertech.services.implementation.PaymentWebhookServiceImp} and
     * {@link com.novatech.cybertech.services.implementation.OrderPaymentConfirmationTransactionalDelegateImp},
     * which both used to inline this same unguarded chain.
     *
     * @return the metadata value, or {@code null} if absent at any level — never throws.
     */
    /**
     * Safely reads the PaymentIntent id ({@code pi_...}) off a Stripe webhook event DTO, with the
     * same null tolerance as {@link #extractMetadata}.
     *
     * @return the PaymentIntent id, or {@code null} if absent at any level — never throws.
     */
    public static String extractPaymentIntentId(final StripeWebhookEventDto dto) {
        if (dto == null || dto.getData() == null || dto.getData().getPaymentIntentPayload() == null) {
            return null;
        }
        return dto.getData().getPaymentIntentPayload().getId();
    }

    public static String extractMetadata(final StripeWebhookEventDto dto, final String metadataKey) {
        if (dto == null || dto.getData() == null || dto.getData().getPaymentIntentPayload() == null
                || dto.getData().getPaymentIntentPayload().getMetadata() == null) {
            return null;
        }
        return dto.getData().getPaymentIntentPayload().getMetadata().get(metadataKey);
    }
}
