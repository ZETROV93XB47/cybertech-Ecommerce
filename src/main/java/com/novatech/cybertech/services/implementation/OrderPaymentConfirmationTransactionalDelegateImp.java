package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.services.core.LoyaltyService;
import com.novatech.cybertech.constants.CyberTechAppConstants;
import com.novatech.cybertech.dto.data.OrderEventDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.OrderItemEntity;
import com.novatech.cybertech.entities.enums.UserEventType;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.events.OrderPaymentConfirmedEvent;
import com.novatech.cybertech.events.PaymentFailedEvent;
import com.novatech.cybertech.events.PaymentRefundedEvent;
import com.novatech.cybertech.events.PaymentSucceededEvent;
import com.novatech.cybertech.exceptions.PaymentNotFoundException;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.services.core.OrderPaymentConfirmationTransactionalDelegate;
import com.novatech.cybertech.services.core.ReturnRefundTransactionalDelegate;
import com.novatech.cybertech.services.core.StockService;
import com.novatech.cybertech.services.core.StoreCreditService;
import com.novatech.cybertech.utils.OrderPaymentUtils;
import com.novatech.cybertech.utils.RecommendationSignalUtils;
import com.novatech.cybertech.utils.UserContactUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Transactional inner half of the payment-confirmation design. See
 * {@link OrderPaymentConfirmationTransactionalDelegate} for the full "why a separate bean /
 * why this write order" rationale.
 *
 * <p>{@link Propagation#REQUIRED} (was REQUIRES_NEW): the methods are called by
 * {@code PaymentOutboxTransactionalDelegateImp#applyWithinTransaction}, whose transaction marks the
 * payment-outbox row DONE — the order change and DONE must commit together, so that a crash in
 * between can neither lose the outcome nor apply it twice. The {@code OrderPaymentConfirmedEvent}
 * listeners (emails, push) fire AFTER_COMMIT of that transaction, on whichever thread applied the
 * row (async listener or recovery job).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderPaymentConfirmationTransactionalDelegateImp implements OrderPaymentConfirmationTransactionalDelegate {

    private static final String ORDER_UUID_METADATA_KEY = CyberTechAppConstants.STRIPE_METADATA_ORDER_UUID;

    /**
     * Source states from which a payment outcome (success / failure) may still be applied:
     * the order is still awaiting its payment result. Any other state means the order has
     * already advanced (PAID and beyond) or is terminal (CANCELED, REFUNDED), so a
     * late/duplicate Stripe webhook for that order is stale and MUST be ignored — otherwise
     * a delayed {@code payment_intent.succeeded} could resurrect a CANCELED/REFUNDED order
     * to PAID, or a delayed {@code payment_intent.payment_failed} could regress a shipped order.
     * Mirrors {@code OrderManagementServiceImp#isOrderInRetryablePaymentStatus} so a retry
     * (order left in PAYMENT_FAILED) still completes to PAID.
     */
    private static final Set<OrderStatus> PAYMENT_PENDING_STATES =
            EnumSet.of(OrderStatus.CREATED, OrderStatus.AWAITING_PAYMENT, OrderStatus.PAYMENT_FAILED);

    /**
     * States from which a refund may legitimately be applied: the payment has succeeded
     * (PAID and beyond) or the order was canceled and is awaiting its {@code charge.refunded}
     * webhook. Excludes an already-REFUNDED order (idempotent no-op) and the never-paid
     * payment-pending states (nothing to refund).
     */
    private static final Set<OrderStatus> REFUNDABLE_STATES =
            EnumSet.of(OrderStatus.PAID, OrderStatus.AWAITING_SHIPPING, OrderStatus.SHIPPED,
                    OrderStatus.DELIVERED, OrderStatus.RETURNED, OrderStatus.CANCELED);

    /**
     * Refunds of these orders are refunds of product returns (see {@link #handleRefundWithinTransaction}):
     * {@code DELIVERED} (returns being refunded) and {@code RETURNED} (every unit returned, a late
     * or duplicate {@code charge.refunded} changes nothing).
     */
    private static final Set<OrderStatus> RETURN_REFUND_STATES = EnumSet.of(OrderStatus.DELIVERED, OrderStatus.RETURNED);

    private final StockService stockService;
    private final OrderRepository orderRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final LoyaltyService loyaltyService;
    private final ReturnRefundTransactionalDelegate returnRefundDelegate;
    private final StoreCreditService storeCreditService;

    /**
     * Commits the reserved stock and marks the order as {@link OrderStatus#PAID} on a successful
     * Stripe payment. The cart is NOT touched here: it is emptied when the order is created
     * (see {@code OrderCreationTransactionalDelegateImp}) — clearing it on every payment success
     * also wiped unrelated items after an {@code updateOrder} complement payment.
     *
     * @throws PaymentNotFoundException when the {@code order_uuid} metadata is missing
     *                                  or no matching order exists
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void handlePaymentSuccessWithinTransaction(final PaymentSucceededEvent event) {

        final UUID orderUuid = extractOrderUuid(OrderPaymentUtils.extractMetadata(event.getStripeEvent(), ORDER_UUID_METADATA_KEY));
        final OrderEntity order = orderRepository.findByUuid(orderUuid).orElseThrow(() -> new PaymentNotFoundException("Order not found for uuid : " + orderUuid));

        if (!PAYMENT_PENDING_STATES.contains(order.getStatus())) {
            log.info("Order {} is in {} (no longer awaiting payment) — ignoring stale/duplicate payment-succeeded event",
                    order.getUuid(), order.getStatus());
            return;
        }
        markPaid(order);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void markPaidWithinTransaction(final OrderEntity order) {
        markPaid(order);
    }

    private void markPaid(final OrderEntity order) {
        order.setStatus(OrderStatus.PAID);
        // Opens the modification window: ShipAllPaidOrdersTasklet ships it once the grace period is over.
        order.setPaidAt(LocalDateTime.now());
        orderRepository.save(order);

        // Stock/Redis-touching call LAST — see the interface javadoc for why.
        stockService.commitStock(order.getUuid());

        log.info("Order {} marked as PAID", order.getUuid());

        // Published only on an actual transition to PAID (a duplicate webhook returned above), and
        // delivered AFTER_COMMIT, so the user is told "payment confirmed" once the PAID row is durable.
        if (order.getUserEntity() != null) {
            eventPublisher.publishEvent(new OrderPaymentConfirmedEvent(OrderEventDto.builder()
                    .orderUuid(order.getUuid())
                    .totalAmount(order.getTotalAmount().getAmount())
                    .totalExclTax(order.getTotalExclTax())
                    .totalVat(order.getTotalVat())
                    .vatBreakdown(order.getVatBreakdown())
                    .orderStatus(order.getStatus())
                    .userContactDto(UserContactUtils.toUserContact(order.getUserEntity()))
                    .build()));
            publishPurchaseSignals(order);
        }
    }

    /**
     * Releases the stock reservation and marks the order as
     * {@link OrderStatus#PAYMENT_FAILED} on a Stripe failure.
     *
     * @throws PaymentNotFoundException when {@code order_uuid} metadata is missing or the
     *                                  order is not found
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void handlePaymentFailedWithinTransaction(final PaymentFailedEvent event) {
        final UUID orderUuid = extractOrderUuid(OrderPaymentUtils.extractMetadata(event.getStripeEvent(), ORDER_UUID_METADATA_KEY));
        final OrderEntity order = orderRepository.findByUuid(orderUuid).orElseThrow(() -> new PaymentNotFoundException("Order not found for uuid : " + orderUuid));

        if (!PAYMENT_PENDING_STATES.contains(order.getStatus())) {
            log.info("Order {} is in {} (no longer awaiting payment) — ignoring stale/duplicate payment-failed event",
                    order.getUuid(), order.getStatus());
            return;
        }

        // A late failure of an earlier attempt must not overwrite a more recent one: after a
        // retryPayment the order is AWAITING_PAYMENT on a NEW PaymentIntent, and applying the old
        // failure would show PAYMENT_FAILED and release the stock the retry just reserved.
        final String failedPaymentIntentId = OrderPaymentUtils.extractPaymentIntentId(event.getStripeEvent());
        if (isSupersededAttempt(order, failedPaymentIntentId)) {
            log.info("Order {}: payment-failed event for {} is not the latest payment attempt — ignoring stale failure",
                    order.getUuid(), failedPaymentIntentId);
            return;
        }

        order.setStatus(OrderStatus.PAYMENT_FAILED);
        orderRepository.save(order);

        // Stock/Redis-touching call LAST — see the interface javadoc for why.
        stockService.releaseStock(order.getUuid());

        log.info("Order {} marked as PAYMENT_FAILED", order.getUuid());
    }

    /**
     * Releases the stock reservation and marks the order as {@link OrderStatus#REFUNDED} on a
     * Stripe refund event.
     *
     * @throws PaymentNotFoundException when {@code order_uuid} metadata is missing or the
     *                                  order is not found
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void handleRefundWithinTransaction(final PaymentRefundedEvent event) {
        final UUID orderUuid = extractOrderUuid(OrderPaymentUtils.extractMetadata(event.getStripeEvent(), ORDER_UUID_METADATA_KEY));
        final OrderEntity order = orderRepository.findByUuid(orderUuid).orElseThrow(() -> new PaymentNotFoundException("Order not found for uuid : " + orderUuid));

        if (!REFUNDABLE_STATES.contains(order.getStatus())) {
            log.info("Order {} is in {} (not refundable / already refunded) — ignoring stale/duplicate refund event",
                    order.getUuid(), order.getStatus());
            return;
        }

        // A delivered order can only be refunded through its returns (cancel / update are closed
        // once shipped): mark the refunded returns, the order becomes RETURNED on a total return
        // and stays DELIVERED otherwise. Never the generic path below: the returned units were
        // restocked and the loyalty points adjusted at acceptance — releaseStock would restock
        // the committed reservation a second time, and REFUNDED is not the status of a return.
        if (RETURN_REFUND_STATES.contains(order.getStatus())) {
            final int refundedReturns = order.getStatus() == OrderStatus.DELIVERED
                    ? returnRefundDelegate.confirmRefundsWithinTransaction(order)
                    : 0;
            log.info("Order {}: refund of a return ({} return(s) marked refunded), order {}",
                    order.getUuid(), refundedReturns, order.getStatus());
            return;
        }

        // Net amount still paid/kept on this order (payments minus refunds already recorded).
        // Mirrors OrderManagementServiceImp#updateOrder's paidAmount calculation so a PARTIAL
        // refund (e.g. the customer dropped one item from an already-paid order) does not get
        // treated as a full refund: releasing stock still reserved for the kept items or flipping
        // the order to the terminal REFUNDED status would be wrong.
        // Store credit counts: an order reduced until its card part is refunded in full is still
        // paid by its store credit, not REFUNDED.
        final BigDecimal netPaid = OrderPaymentUtils.netPaidIncludingStoreCredit(order);

        if (netPaid.compareTo(BigDecimal.ZERO) > 0) {
            log.info("Order {} received a partial refund; {} still paid/kept — leaving status at {} and stock untouched.",
                    order.getUuid(), netPaid, order.getStatus());
            return;
        }

        order.setStatus(OrderStatus.REFUNDED);
        orderRepository.save(order);
        loyaltyService.restoreRedeemedPoints(order);
        storeCreditService.restoreAllForOrder(order);

        // Stock/Redis-touching call LAST — see the interface javadoc for why.
        stockService.releaseStock(order.getUuid());

        log.info("Order {} marked as REFUNDED", order.getUuid());
    }

    /**
     * One PURCHASE recommendation signal per product of the order, written after commit. After a
     * complement payment (modified paid order back to PAID) the products already counted for this
     * order are skipped by {@code UserEventService#recordServerSignals} (idempotent on
     * orderUuid + productUuid).
     */
    private void publishPurchaseSignals(final OrderEntity order) {
        if (order.getOrderItemEntities() == null) {
            return;
        }
        final String keycloakId = order.getUserEntity().getKeycloakId();
        RecommendationSignalUtils.publish(eventPublisher, this, order.getOrderItemEntities().stream()
                .map(OrderItemEntity::getProductEntity)
                .filter(Objects::nonNull)
                .distinct()
                .map(product -> RecommendationSignalUtils.signal(UserEventType.PURCHASE, keycloakId, product, order.getUuid()))
                .toList());
    }

    /**
     * {@code true} when {@code paymentIntentId} is known and is NOT the order's latest PAYMENT
     * attempt. An unknown id (malformed event) keeps the previous behaviour: the failure applies.
     */
    private static boolean isSupersededAttempt(final OrderEntity order, final String paymentIntentId) {
        return paymentIntentId != null && OrderPaymentUtils.latestPaymentAttempt(order)
                .map(latest -> !paymentIntentId.equals(latest.getStripePaymentID()))
                .orElse(false);
    }

    /**
     * Null-guard: extracts the order UUID from the raw metadata value, raising a
     * domain-level {@link PaymentNotFoundException} when it is missing or unparseable instead
     * of letting a raw {@link NullPointerException} from {@code UUID.fromString(null)} bubble
     * out to the caller as a fatal.
     */
    private static UUID extractOrderUuid(final String rawOrderUuid) {
        return Optional.ofNullable(rawOrderUuid)
                .map(value -> {
                    try {
                        return UUID.fromString(value);
                    } catch (IllegalArgumentException ex) {
                        throw new PaymentNotFoundException("Payment event order_uuid metadata is not a valid UUID: " + value);
                    }
                })
                .orElseThrow(() -> new PaymentNotFoundException("Payment event missing order_uuid metadata"));
    }
}
