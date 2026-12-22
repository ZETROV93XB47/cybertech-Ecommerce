package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.events.ReturnRefundedEvent;
import com.novatech.cybertech.services.core.StoreCreditService;
import com.novatech.cybertech.dto.data.ReturnRefund;
import com.novatech.cybertech.dto.data.ReturnRefundLine;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.ReturnItemEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.enums.ReturnInspectionDecision;
import com.novatech.cybertech.entities.enums.ReturnReason;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.events.ReturnAcceptedEvent;
import com.novatech.cybertech.events.ReturnRefusedEvent;
import com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException;
import com.novatech.cybertech.exceptions.ReturnRequestNotFoundException;
import com.novatech.cybertech.mappers.entity.ReturnRequestMapper;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.services.core.CreditNoteService;
import com.novatech.cybertech.services.core.LoyaltyService;
import com.novatech.cybertech.services.core.ReturnSettlementTransactionalDelegate;
import com.novatech.cybertech.services.core.StockService;
import com.novatech.cybertech.utils.OrderPaymentUtils;
import com.novatech.cybertech.utils.ReturnEventUtils;
import com.novatech.cybertech.utils.ReturnRefundCalculationUtils;
import com.novatech.cybertech.utils.ReturnRefundUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** See {@link ReturnSettlementTransactionalDelegate}. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReturnSettlementTransactionalDelegateImp implements ReturnSettlementTransactionalDelegate {

    /** Reasons whose units go back on sale; the others ({@code DEFECTIVE}, {@code DAMAGED_IN_TRANSIT}) are scrapped. */
    private static final Set<ReturnReason> RESTOCKED_REASONS = EnumSet.of(ReturnReason.WITHDRAWAL, ReturnReason.WRONG_ITEM);
    /** Returns whose units are settled: their refund is computed (and requested or done). */
    private static final Set<ReturnStatus> SETTLED_STATUSES = EnumSet.of(ReturnStatus.ACCEPTED, ReturnStatus.REFUNDED);
    private static final String RETURN_PREFIX = "Return request ";

    private final OrderRepository orderRepository;
    private final ReturnRequestRepository returnRequestRepository;
    private final ReturnRequestMapper returnRequestMapper;
    private final StockService stockService;
    private final LoyaltyService loyaltyService;
    private final CreditNoteService creditNoteService;
    private final StoreCreditService storeCreditService;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ReturnRequestResponseDto inspect(final UUID orderUuid, final UUID returnUuid, final ReturnInspectionDecision decision,
                                            final String refusalReason) {
        // First statement: the order lock (see the interface).
        final OrderEntity order = orderRepository.lockByUuid(orderUuid).orElseThrow(() -> notFound(returnUuid));
        final ReturnRequestEntity returnRequest = returnRequestRepository.findByUuid(returnUuid)
                .filter(found -> Objects.equals(found.getOrder().getId(), order.getId()))
                .orElseThrow(() -> notFound(returnUuid));
        if (returnRequest.getStatus() != ReturnStatus.RECEIVED) {
            throw new InvalidReturnStatusTransitionException(RETURN_PREFIX + returnUuid + " is " + returnRequest.getStatus()
                    + ": only a " + ReturnStatus.RECEIVED + " return can be inspected");
        }
        final LocalDateTime now = LocalDateTime.now();
        returnRequest.setInspectedAt(now);
        if (decision == ReturnInspectionDecision.REFUSE) {
            refuse(returnRequest, refusalReason);
        } else {
            accept(order, returnRequest, now);
        }
        final ReturnRequestEntity saved = returnRequestRepository.saveAndFlush(returnRequest);
        return returnRequestMapper.toResponseDto(saved);
    }

    /** No refund, nothing restocked: the products are sent back to the customer. */
    private void refuse(final ReturnRequestEntity returnRequest, final String refusalReason) {
        returnRequest.setStatus(ReturnStatus.REFUSED_AFTER_INSPECTION);
        returnRequest.setRefusalReason(refusalReason == null ? null : refusalReason.strip());
        returnRequest.getItems().forEach(item -> item.setRestocked(false));
        log.info("Return {} refused after inspection: {}", returnRequest.getUuid(), returnRequest.getRefusalReason());
        eventPublisher.publishEvent(new ReturnRefusedEvent(ReturnEventUtils.toEventDto(returnRequest)));
    }

    private void accept(final OrderEntity order, final ReturnRequestEntity returnRequest, final LocalDateTime now) {
        final List<ReturnRequestEntity> settledBefore = returnRequestRepository.findByOrder_Id(order.getId()).stream()
                .filter(other -> !Objects.equals(other.getId(), returnRequest.getId()))
                .filter(other -> SETTLED_STATUSES.contains(other.getStatus()))
                .toList();

        // 1) Refund, frozen on the return. Capped at what is still paid, card and store credit.
        final BigDecimal remainingCardPaid = remainingCardPaid(order, settledBefore).max(BigDecimal.ZERO);
        final ReturnRefund refund = ReturnRefundCalculationUtils.compute(refundLines(order, returnRequest, settledBefore),
                order.getDiscountAmount(), order.getShippingCost(), remainingCardPaid.add(OrderPaymentUtils.storeCreditOf(order)));
        returnRequest.setStatus(ReturnStatus.ACCEPTED);
        returnRequest.setAcceptedAt(now);
        returnRequest.setTotalReturn(refund.totalReturn());
        returnRequest.setRefundAmount(refund.refundAmount());
        returnRequest.setRefundShippingAmount(refund.shippingAmount());
        returnRequest.setVatBreakdown(refund.vat().breakdown());
        // Lot C2b: the card part first (as updateOrder does), the rest back to the order's store credit.
        final BigDecimal restored = restoreStoreCreditPart(order, returnRequest, refund.refundAmount().subtract(remainingCardPaid));
        // Credit note in the same transaction (its invoice first if the order has none).
        creditNoteService.issueForReturn(order, returnRequest, refund);

        // 2) Restock by reason.
        final boolean restocked = RESTOCKED_REASONS.contains(returnRequest.getReason());
        returnRequest.getItems().forEach(item -> item.setRestocked(restocked));
        if (restocked) {
            stockService.restock(returnRequest.getItems().stream()
                    .collect(Collectors.toMap(item -> item.getOrderItem().getProductEntity().getUuid(), ReturnItemEntity::getQuantity, Integer::sum)));
        }

        // 3) Loyalty: points earned on the refunded products, then the reward of a total return.
        final BigDecimal productsRefundedBefore = settledBefore.stream()
                .map(ReturnSettlementTransactionalDelegateImp::productsRefundOf)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        final int pointsRemoved = loyaltyService.removeReturnedPoints(returnRequest, productsRefundedBefore);
        final int rewardPointsRestored = refund.totalReturn() ? loyaltyService.restoreRedeemedPoints(order) : 0;

        log.info("Return {} of order {} accepted: refund {} (shipping {}, {} back to the order's store credit), total return {}, restocked {}, "
                        + "{} loyalty point(s) removed, {} reward point(s) given back",
                returnRequest.getUuid(), order.getUuid(), refund.refundAmount(), refund.shippingAmount(), restored, refund.totalReturn(),
                restocked, pointsRemoved, rewardPointsRestored);
        // 4) Store credit: credited and refunded now. Card: the Stripe refund is requested after
        //    commit (ReturnRefundListener), the return is REFUNDED on charge.refunded. Nothing
        //    left for the card (order paid by store credit): refunded now as well.
        if (ReturnRefundUtils.isStoreCredit(returnRequest)) {
            refundAsStoreCredit(order, returnRequest, now);
        } else if (ReturnRefundUtils.cardPartOf(returnRequest).signum() == 0) {
            refundWithoutCard(order, returnRequest, now);
        } else {
            eventPublisher.publishEvent(new ReturnAcceptedEvent(ReturnEventUtils.toEventDto(returnRequest)));
        }
    }

    /**
     * Gives {@code amount} (when positive) back to the store credit the order was paid with, to the
     * lots it came from, and records it on the return.
     *
     * @return the amount given back, 0 when nothing was due
     */
    private BigDecimal restoreStoreCreditPart(final OrderEntity order, final ReturnRequestEntity returnRequest, final BigDecimal amount) {
        if (amount.signum() <= 0 || OrderPaymentUtils.storeCreditOf(order).signum() <= 0) {
            return BigDecimal.ZERO;
        }
        final BigDecimal restored = storeCreditService.restoreForOrder(order, amount);
        if (restored.compareTo(amount) != 0) {
            log.warn("Return {} of order {}: {} due back to the store credit, {} given back", returnRequest.getUuid(), order.getUuid(), amount, restored);
        }
        returnRequest.setStoreCreditRestoredAmount(restored);
        return restored;
    }

    /**
     * Lot C2b: a card return whose whole refund went back to the order's store credit. No Stripe
     * refund to wait for, so the return is over at once, as for a {@code STORE_CREDIT} return.
     */
    private void refundWithoutCard(final OrderEntity order, final ReturnRequestEntity returnRequest, final LocalDateTime now) {
        closeRefunded(order, returnRequest, now);
        log.info("Return {} of order {} refunded on the order's store credit ({})", returnRequest.getUuid(), order.getUuid(),
                returnRequest.getRefundAmount());
        eventPublisher.publishEvent(new ReturnRefundedEvent(ReturnEventUtils.toEventDto(returnRequest)));
    }

    /**
     * Lot C of the VAT 2/2 spec: the refund goes to the customer's store credit, so the return
     * is over at once (no Stripe refund, no charge.refunded to wait for). Same effects as a
     * confirmed card refund: refunded amount on the order, order RETURNED on a total return.
     */
    private void refundAsStoreCredit(final OrderEntity order, final ReturnRequestEntity returnRequest, final LocalDateTime now) {
        storeCreditService.creditForReturn(returnRequest);
        closeRefunded(order, returnRequest, now);
        log.info("Return {} of order {} refunded as store credit ({})", returnRequest.getUuid(), order.getUuid(), returnRequest.getRefundAmount());
        eventPublisher.publishEvent(new ReturnRefundedEvent(ReturnEventUtils.toEventDto(returnRequest)));
    }

    /** Refunded at {@code now}, order RETURNED on a total return. */
    private void closeRefunded(final OrderEntity order, final ReturnRequestEntity returnRequest, final LocalDateTime now) {
        ReturnRefundUtils.markRefunded(order, returnRequest, now);
        if (returnRequest.isTotalReturn()) {
            order.setStatus(OrderStatus.RETURNED);
            log.info("Order {} marked as RETURNED", order.getUuid());
        }
        orderRepository.save(order);
    }

    /** Every current line of the order, with the units already settled and those of this return. */
    private static List<ReturnRefundLine> refundLines(final OrderEntity order, final ReturnRequestEntity returnRequest,
                                                      final List<ReturnRequestEntity> settledBefore) {
        final Map<Long, Integer> settledByLine = unitsByLine(settledBefore.stream().flatMap(other -> other.getItems().stream()).toList());
        final Map<Long, Integer> returnedByLine = unitsByLine(returnRequest.getItems());
        return order.getOrderItemEntities().stream()
                .map(line -> new ReturnRefundLine(line.getId(), line.getUnitPrice(), line.getQuantity(), line.getVatRate(),
                        settledByLine.getOrDefault(line.getId(), 0), returnedByLine.getOrDefault(line.getId(), 0)))
                .toList();
    }

    private static Map<Long, Integer> unitsByLine(final List<ReturnItemEntity> items) {
        return items.stream().collect(Collectors.toMap(item -> item.getOrderItem().getId(), ReturnItemEntity::getQuantity, Integer::sum));
    }

    /**
     * What the customer still has paid by card: captured payments minus the refunds Stripe accepted,
     * minus the card part of the earlier accepted returns still to refund (refund not requested or
     * not accepted yet), minus the card part of the earlier returns refunded as store credit (never
     * refunded on the card). The store credit still paying the order ({@code storeCreditAmount},
     * lowered by each restore) comes on top.
     */
    private static BigDecimal remainingCardPaid(final OrderEntity order, final List<ReturnRequestEntity> settledBefore) {
        final BigDecimal outstanding = settledBefore.stream()
                .filter(other -> other.getStatus() == ReturnStatus.ACCEPTED && !ReturnRefundUtils.isStoreCredit(other))
                .map(other -> ReturnRefundUtils.outstandingRefund(order, other))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        final BigDecimal storeCredited = settledBefore.stream()
                .filter(ReturnRefundUtils::isStoreCredit)
                .map(ReturnRefundUtils::cardPartOf)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return OrderPaymentUtils.netPaidAmount(order).subtract(outstanding).subtract(storeCredited);
    }

    private static BigDecimal productsRefundOf(final ReturnRequestEntity returnRequest) {
        final BigDecimal refund = returnRequest.getRefundAmount() != null ? returnRequest.getRefundAmount() : BigDecimal.ZERO;
        final BigDecimal shipping = returnRequest.getRefundShippingAmount() != null ? returnRequest.getRefundShippingAmount() : BigDecimal.ZERO;
        return refund.subtract(shipping);
    }

    private static ReturnRequestNotFoundException notFound(final UUID returnUuid) {
        return new ReturnRequestNotFoundException(RETURN_PREFIX + returnUuid + " not found");
    }
}
