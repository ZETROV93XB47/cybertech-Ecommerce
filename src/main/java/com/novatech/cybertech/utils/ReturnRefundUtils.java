package com.novatech.cybertech.utils;

import java.time.LocalDateTime;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.RefundMethod;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.novatech.cybertech.constants.CyberTechAppConstants.RETURN_REFUND_IDEMPOTENCY_KEY_PREFIX;

/**
 * Links the REFUND payment rows of a product return to the return, by idempotency key:
 * {@code return-<returnUuid>} for the part refunded on the order's latest captured payment (the
 * only one in practice), {@code return-<returnUuid>-<paymentId>} for a part refunded on an
 * earlier payment (order paid in two steps after an {@code updateOrder}). The same key is sent to
 * Stripe, so a retry never refunds twice. Once Stripe reported a refund of the return failed
 * ({@code refund.failed}), its next request uses a new series of keys ({@code -r<generation>}
 * suffix): under the old key Stripe would replay the old refund for 24 h instead of creating one.
 */
public final class ReturnRefundUtils {

    private static final String PAYMENT_SEPARATOR = "-";
    private static final String GENERATION_SEPARATOR = "-r";
    private static final int UUID_LENGTH = 36;

    private ReturnRefundUtils() {
    }

    /** Key of the part of the refund taken from the order's latest captured payment. */
    public static String idempotencyKey(final UUID returnUuid) {
        return RETURN_REFUND_IDEMPOTENCY_KEY_PREFIX + returnUuid;
    }

    /**
     * Key of the part of the refund taken from {@code payment}.
     *
     * @param latestCapturedPayment {@code payment} is the order's latest captured payment
     */
    public static String idempotencyKey(final UUID returnUuid, final PaymentEntity payment, final boolean latestCapturedPayment) {
        return latestCapturedPayment ? idempotencyKey(returnUuid) : idempotencyKey(returnUuid) + PAYMENT_SEPARATOR + payment.getId();
    }

    /**
     * Key of the part of the refund taken from {@code payment}, in the series {@code generation}
     * (0 until a refund of the return failed after Stripe accepted it, then one more per failure).
     */
    public static String idempotencyKey(final UUID returnUuid, final PaymentEntity payment, final boolean latestCapturedPayment,
                                        final int generation) {
        final String key = idempotencyKey(returnUuid, payment, latestCapturedPayment);
        return generation > 0 ? key + GENERATION_SEPARATOR + generation : key;
    }

    /**
     * The return a REFUND row belongs to, read from its idempotency key; empty for a refund that
     * is not one of a return ({@code cancelOrder}, {@code updateOrder}).
     */
    public static Optional<UUID> returnUuidOf(final PaymentEntity payment) {
        final String key = payment.getIdempotencyKey();
        if (key == null || !key.startsWith(RETURN_REFUND_IDEMPOTENCY_KEY_PREFIX)
                || key.length() < RETURN_REFUND_IDEMPOTENCY_KEY_PREFIX.length() + UUID_LENGTH) {
            return Optional.empty();
        }
        try {
            final int start = RETURN_REFUND_IDEMPOTENCY_KEY_PREFIX.length();
            return Optional.of(UUID.fromString(key.substring(start, start + UUID_LENGTH)));
        } catch (IllegalArgumentException notAUuid) {
            return Optional.empty();
        }
    }

    /** {@code true} when {@code payment} is a refund row of the return {@code returnUuid}. */
    public static boolean isRefundOf(final PaymentEntity payment, final UUID returnUuid) {
        final String key = payment.getIdempotencyKey();
        final String base = idempotencyKey(returnUuid);
        return key != null && (key.equals(base) || key.startsWith(base + PAYMENT_SEPARATOR));
    }

    /** What Stripe accepted to refund (succeeded or pending) for the return {@code returnUuid}. */
    public static BigDecimal effectiveRefundedAmount(final OrderEntity order, final UUID returnUuid) {
        return attemptsOf(order).stream()
                .filter(OrderPaymentUtils::isEffectiveRefund)
                .filter(payment -> isRefundOf(payment, returnUuid))
                .map(payment -> payment.getAmount().getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * What is left to refund on the card for an accepted return: its card part
     * ({@link #cardPartOf}) minus what Stripe already accepted, never negative.
     */
    public static BigDecimal outstandingRefund(final OrderEntity order, final ReturnRequestEntity returnRequest) {
        return cardPartOf(returnRequest).subtract(effectiveRefundedAmount(order, returnRequest.getUuid())).max(BigDecimal.ZERO);
    }

    /** Part of the refund given back to the order's store credit (lot C2b), 0 without. */
    public static BigDecimal storeCreditRestoredOf(final ReturnRequestEntity returnRequest) {
        return returnRequest.getStoreCreditRestoredAmount() == null ? BigDecimal.ZERO : returnRequest.getStoreCreditRestoredAmount();
    }

    /**
     * Part of the refund not given back to the order's store credit: refunded on the card, or
     * credited as a new store credit lot for a {@code STORE_CREDIT} return. Never negative.
     */
    public static BigDecimal cardPartOf(final ReturnRequestEntity returnRequest) {
        final BigDecimal refundAmount = returnRequest.getRefundAmount() == null ? BigDecimal.ZERO : returnRequest.getRefundAmount();
        return refundAmount.subtract(storeCreditRestoredOf(returnRequest)).max(BigDecimal.ZERO);
    }

    /** The refund method of a return; {@code CARD} for a return requested before store credit existed. */
    public static RefundMethod refundMethodOf(final ReturnRequestEntity returnRequest) {
        return returnRequest.getRefundMethod() != null ? returnRequest.getRefundMethod() : RefundMethod.CARD;
    }

    /** {@code true} when the return is refunded as store credit rather than on the card. */
    public static boolean isStoreCredit(final ReturnRequestEntity returnRequest) {
        return refundMethodOf(returnRequest) == RefundMethod.STORE_CREDIT;
    }

    /**
     * Marks an accepted return refunded at {@code now} and adds its refund to the order's
     * {@code returnedAmount} (Stripe confirmation, or store credit at the acceptance).
     */
    public static void markRefunded(final OrderEntity order, final ReturnRequestEntity returnRequest, final LocalDateTime now) {
        returnRequest.setStatus(ReturnStatus.REFUNDED);
        returnRequest.setRefundedAt(now);
        order.setReturnedAmount((order.getReturnedAmount() != null ? order.getReturnedAmount() : BigDecimal.ZERO)
                .add(returnRequest.getRefundAmount() != null ? returnRequest.getRefundAmount() : BigDecimal.ZERO));
    }

    /**
     * {@link #markRefunded}, then the order becomes {@code RETURNED} when the return is total
     * (a partial one leaves it {@code DELIVERED}). The caller saves the order.
     */
    public static void markRefundedClosingTotal(final OrderEntity order, final ReturnRequestEntity returnRequest, final LocalDateTime now) {
        markRefunded(order, returnRequest, now);
        if (returnRequest.isTotalReturn()) {
            order.setStatus(OrderStatus.RETURNED);
        }
    }

    private static List<PaymentEntity> attemptsOf(final OrderEntity order) {
        return Optional.ofNullable(order.getPaymentAttempts()).orElse(List.of());
    }
}
