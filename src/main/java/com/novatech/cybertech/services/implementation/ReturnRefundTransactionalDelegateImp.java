package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.dto.data.AdminAlertDto;
import com.novatech.cybertech.entities.enums.AdminAlertType;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.entities.valueObjects.Money;
import com.novatech.cybertech.events.AdminAlertEvent;
import com.novatech.cybertech.events.ReturnRefundFailedEvent;
import com.novatech.cybertech.events.ReturnRefundedEvent;
import com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException;
import com.novatech.cybertech.exceptions.ReturnRequestNotFoundException;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.services.core.PaymentService;
import com.novatech.cybertech.services.core.ReturnRefundTransactionalDelegate;
import com.novatech.cybertech.utils.OrderPaymentUtils;
import com.novatech.cybertech.utils.ReturnEventUtils;
import com.novatech.cybertech.utils.ReturnRefundUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** See {@link ReturnRefundTransactionalDelegate}. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReturnRefundTransactionalDelegateImp implements ReturnRefundTransactionalDelegate {

    private static final int MAX_ERROR_LENGTH = 1000;
    private static final String REJECTED_ERROR = "Refund rejected by the payment processor: ";
    private static final String NOT_REFUNDABLE_ERROR = "Not enough left to refund on the order's payments, missing ";
    private static final String RETURN_PREFIX = "Return request ";
    private static final String NOT_PENDING_REFUND = ": only an ACCEPTED card return whose refund Stripe has not accepted yet can be ";
    private static final String REFUND_FAILED_ERROR = "Refund failed at the bank after Stripe accepted it (refund.failed): ";

    private final ReturnRequestRepository returnRequestRepository;
    private final OrderRepository orderRepository;
    private final PaymentService paymentService;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${cybertech.returns.refund-max-attempts:5}")
    private int maxAttempts;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean requestWithinTransaction(final UUID returnUuid) {
        final ReturnRequestEntity returnRequest = returnRequestRepository.lockByUuid(returnUuid).orElse(null);
        if (returnRequest == null || returnRequest.getStatus() != ReturnStatus.ACCEPTED || returnRequest.getRefundRequestedAt() != null) {
            log.debug("Return {}: no refund to request", returnUuid);
            return false;
        }
        final OrderEntity order = returnRequest.getOrder();
        final List<PaymentEntity> capturedLatestFirst = Optional.ofNullable(order.getPaymentAttempts()).orElse(List.of()).stream()
                .filter(OrderPaymentUtils::isCapturedPayment)
                .sorted(Comparator.comparing(PaymentEntity::getCreatedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(PaymentEntity::getId, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .reversed())
                .toList();

        // Stateful allocation over the payments (what is left shrinks), as in updateOrder's
        // refundDifference: a plain loop reads clearer than a stream with an accumulator.
        BigDecimal left = ReturnRefundUtils.outstandingRefund(order, returnRequest);
        final List<PaymentEntity> refunds = new ArrayList<>();
        for (int i = 0; i < capturedLatestFirst.size() && left.signum() > 0; i++) {
            final PaymentEntity payment = capturedLatestFirst.get(i);
            final String key = ReturnRefundUtils.idempotencyKey(returnRequest.getUuid(), payment, i == 0, returnRequest.getRefundGeneration());
            if (hasEffectiveRefund(order, key)) {
                continue;
            }
            final BigDecimal share = OrderPaymentUtils.remainingRefundable(order, payment).min(left);
            if (share.signum() <= 0) {
                continue;
            }
            final PaymentEntity refund = paymentService.refundWithIdempotencyKey(order, payment,
                    new Money(share, payment.getAmount().getCurrencyCode()), key);
            refunds.add(refund);
            if (OrderPaymentUtils.isRejected(refund)) {
                break;
            }
            left = left.subtract(share);
        }

        final Optional<PaymentEntity> rejected = refunds.stream().filter(OrderPaymentUtils::isRejected).findFirst();
        if (rejected.isPresent()) {
            countFailure(returnRequest, REJECTED_ERROR + rejected.get().getStatus());
            returnRequestRepository.save(returnRequest);
            return false;
        }
        if (left.signum() > 0) {
            countFailure(returnRequest, NOT_REFUNDABLE_ERROR + left);
            returnRequestRepository.save(returnRequest);
            return false;
        }
        returnRequest.setRefundRequestedAt(LocalDateTime.now());
        returnRequest.setRefundLastError(null);
        returnRequestRepository.save(returnRequest);
        log.info("Return {}: card refund of {} requested ({} payment refund(s))", returnUuid, ReturnRefundUtils.cardPartOf(returnRequest), refunds.size());
        if (ReturnRefundUtils.cardPartOf(returnRequest).signum() == 0) {
            // Nothing was sent to Stripe, so no charge.refunded will ever confirm it.
            confirm(order, ReturnRefundTransactionalDelegateImp::isSucceededRefund);
        }
        return true;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void resetAttemptsWithinTransaction(final UUID returnUuid) {
        final ReturnRequestEntity returnRequest = returnRequestRepository.lockByUuid(returnUuid).orElseThrow(() -> notFound(returnUuid));
        requirePendingCardRefund(returnRequest, "retried");
        log.info("Return {}: refund retried by an admin after {} failed attempt(s)", returnUuid, returnRequest.getRefundAttempts());
        returnRequest.setRefundAttempts(0);
        returnRequestRepository.save(returnRequest);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markRefundedManuallyWithinTransaction(final UUID returnUuid, final String note) {
        final UUID orderUuid = returnRequestRepository.findOrderUuidByUuid(returnUuid).orElseThrow(() -> notFound(returnUuid));
        final OrderEntity order = orderRepository.lockByUuid(orderUuid).orElseThrow(() -> notFound(returnUuid));
        final ReturnRequestEntity returnRequest = returnRequestRepository.lockByUuid(returnUuid).orElseThrow(() -> notFound(returnUuid));
        requirePendingCardRefund(returnRequest, "settled by hand");
        returnRequest.setManualRefundNote(note.strip());
        returnRequest.setRefundLastError(null);
        ReturnRefundUtils.markRefundedClosingTotal(order, returnRequest, LocalDateTime.now());
        returnRequestRepository.save(returnRequest);
        orderRepository.save(order);
        log.warn("Return {} of order {} settled by hand by an admin ({} outstanding on the card): {}", returnUuid, order.getUuid(),
                ReturnRefundUtils.outstandingRefund(order, returnRequest), returnRequest.getManualRefundNote());
        eventPublisher.publishEvent(new ReturnRefundedEvent(ReturnEventUtils.toEventDto(returnRequest)));
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public boolean reopenFailedRefundWithinTransaction(final OrderEntity order, final UUID returnUuid, final String failureReason) {
        final ReturnRequestEntity returnRequest = returnRequestRepository.lockByUuid(returnUuid).orElse(null);
        if (returnRequest == null) {
            log.error("Return {} of the failed refund not found (order {})", returnUuid, order.getUuid());
            return false;
        }
        if (returnRequest.getStatus() == ReturnStatus.REFUNDED && returnRequest.getManualRefundNote() == null) {
            reopenRefunded(order, returnRequest);
        } else if (returnRequest.getStatus() != ReturnStatus.ACCEPTED) {
            log.error("Return {} is {}{}: its failed refund is not reopened (order {})", returnUuid, returnRequest.getStatus(),
                    returnRequest.getManualRefundNote() != null ? " (settled by hand)" : "", order.getUuid());
            return false;
        }
        // Not retried on its own: the same card would most likely refuse it again. A new key
        // series, or Stripe would replay the failed refund for 24 h on an admin retry.
        returnRequest.setRefundRequestedAt(null);
        returnRequest.setRefundGeneration(returnRequest.getRefundGeneration() + 1);
        returnRequest.setRefundAttempts(Math.max(returnRequest.getRefundAttempts(), maxAttempts));
        returnRequest.setRefundLastError(truncated(REFUND_FAILED_ERROR + failureReason));
        returnRequestRepository.save(returnRequest);
        orderRepository.save(order);
        final BigDecimal outstanding = ReturnRefundUtils.outstandingRefund(order, returnRequest);
        log.error("Return {} of order {}: refund failed at the bank after Stripe accepted it ({}), {} to refund by hand",
                returnUuid, order.getUuid(), failureReason, outstanding);
        eventPublisher.publishEvent(new ReturnRefundFailedEvent(ReturnEventUtils.toEventDto(returnRequest)));
        eventPublisher.publishEvent(new AdminAlertEvent(alertOf(AdminAlertType.RETURN_REFUND_FAILED, order, returnRequest, outstanding, null,
                failureReason)));
        return true;
    }

    /**
     * A return already {@code REFUNDED} (its {@code charge.refunded} came, or the confirmation
     * fallback ran) back to {@code ACCEPTED}: what {@link ReturnRefundUtils#markRefundedClosingTotal}
     * did is undone, so settling it again does not count its refund twice.
     */
    private static void reopenRefunded(final OrderEntity order, final ReturnRequestEntity returnRequest) {
        returnRequest.setStatus(ReturnStatus.ACCEPTED);
        returnRequest.setRefundedAt(null);
        final BigDecimal returned = order.getReturnedAmount() != null ? order.getReturnedAmount() : BigDecimal.ZERO;
        final BigDecimal refund = returnRequest.getRefundAmount() != null ? returnRequest.getRefundAmount() : BigDecimal.ZERO;
        order.setReturnedAmount(returned.subtract(refund).max(BigDecimal.ZERO));
        if (returnRequest.isTotalReturn() && order.getStatus() == OrderStatus.RETURNED) {
            order.setStatus(OrderStatus.DELIVERED);
        }
    }

    private static AdminAlertDto alertOf(final AdminAlertType type, final OrderEntity order, final ReturnRequestEntity returnRequest,
                                         final BigDecimal amount, final Integer attempts, final String error) {
        return AdminAlertDto.builder()
                .type(type)
                .orderUuid(order != null ? order.getUuid() : null)
                .returnUuid(returnRequest.getUuid())
                .customerEmail(returnRequest.getUser() != null ? returnRequest.getUser().getEmail() : null)
                .amount(amount)
                .attempts(attempts)
                .error(error)
                .occurredAt(LocalDateTime.now())
                .build();
    }

    private static String truncated(final String error) {
        return error == null ? null : error.substring(0, Math.min(error.length(), MAX_ERROR_LENGTH));
    }

    /** An ACCEPTED card return whose refund Stripe has not accepted yet; 409 otherwise. */
    private static void requirePendingCardRefund(final ReturnRequestEntity returnRequest, final String action) {
        if (returnRequest.getStatus() != ReturnStatus.ACCEPTED || returnRequest.getRefundRequestedAt() != null
                || ReturnRefundUtils.isStoreCredit(returnRequest)) {
            throw new InvalidReturnStatusTransitionException(RETURN_PREFIX + returnRequest.getUuid() + " is " + returnRequest.getStatus()
                    + (returnRequest.getRefundRequestedAt() != null ? " with its refund accepted by Stripe" : "")
                    + NOT_PENDING_REFUND + action);
        }
    }

    private static ReturnRequestNotFoundException notFound(final UUID returnUuid) {
        return new ReturnRequestNotFoundException(RETURN_PREFIX + returnUuid + " not found");
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailureWithinTransaction(final UUID returnUuid, final String error) {
        returnRequestRepository.lockByUuid(returnUuid).ifPresent(returnRequest -> {
            countFailure(returnRequest, error);
            returnRequestRepository.save(returnRequest);
        });
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public int confirmRefundsWithinTransaction(final OrderEntity order) {
        return confirm(order, OrderPaymentUtils::isEffectiveRefund);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int confirmSucceededRefundsWithinTransaction(final UUID orderUuid) {
        return orderRepository.lockByUuid(orderUuid)
                .map(order -> confirm(order, ReturnRefundTransactionalDelegateImp::isSucceededRefund))
                .orElse(0);
    }

    /**
     * Marks refunded the accepted returns of {@code order} whose refund was requested and whose
     * every refund row matches {@code accepted}, with nothing left outstanding.
     */
    private int confirm(final OrderEntity order, final Predicate<PaymentEntity> accepted) {
        final List<ReturnRequestEntity> confirmed = returnRequestRepository.findByOrder_Id(order.getId()).stream()
                .filter(returnRequest -> returnRequest.getStatus() == ReturnStatus.ACCEPTED && returnRequest.getRefundRequestedAt() != null)
                .filter(returnRequest -> ReturnRefundUtils.outstandingRefund(order, returnRequest).signum() == 0)
                .filter(returnRequest -> refundRowsOf(order, returnRequest).allMatch(accepted))
                .toList();
        if (confirmed.isEmpty()) {
            return 0;
        }
        final LocalDateTime now = LocalDateTime.now();
        confirmed.forEach(returnRequest -> {
            ReturnRefundUtils.markRefundedClosingTotal(order, returnRequest, now);
            eventPublisher.publishEvent(new ReturnRefundedEvent(ReturnEventUtils.toEventDto(returnRequest)));
            log.info("Return {} of order {} refunded ({})", returnRequest.getUuid(), order.getUuid(), returnRequest.getRefundAmount());
        });
        returnRequestRepository.saveAll(confirmed);
        // A total return closes the order (markRefundedClosingTotal); a partial one leaves it DELIVERED.
        if (confirmed.stream().anyMatch(ReturnRequestEntity::isTotalReturn)) {
            log.info("Order {} marked as RETURNED", order.getUuid());
        }
        orderRepository.save(order);
        return confirmed.size();
    }

    private static Stream<PaymentEntity> refundRowsOf(final OrderEntity order, final ReturnRequestEntity returnRequest) {
        return Optional.ofNullable(order.getPaymentAttempts()).orElse(List.of()).stream()
                .filter(payment -> ReturnRefundUtils.isRefundOf(payment, returnRequest.getUuid()))
                .filter(payment -> !OrderPaymentUtils.isRejected(payment));
    }

    private static boolean isSucceededRefund(final PaymentEntity payment) {
        return payment.getStatus() == PaymentAttemptStatus.SUCCESS;
    }

    private static boolean hasEffectiveRefund(final OrderEntity order, final String key) {
        return Optional.ofNullable(order.getPaymentAttempts()).orElse(List.of()).stream()
                .anyMatch(payment -> key.equals(payment.getIdempotencyKey()) && OrderPaymentUtils.isEffectiveRefund(payment));
    }

    private void countFailure(final ReturnRequestEntity returnRequest, final String error) {
        returnRequest.setRefundAttempts(returnRequest.getRefundAttempts() + 1);
        returnRequest.setRefundLastError(truncated(error));
        if (returnRequest.getRefundAttempts() >= maxAttempts) {
            log.error("Return {}: refund request failed {} time(s), giving up — refund {} by hand (order {}). Last error: {}",
                    returnRequest.getUuid(), returnRequest.getRefundAttempts(), returnRequest.getRefundAmount(),
                    returnRequest.getOrder().getUuid(), returnRequest.getRefundLastError());
            if (returnRequest.getRefundAttempts() == maxAttempts) {
                // Once per series: the retry job stops here, an admin retry starts a new series.
                eventPublisher.publishEvent(new AdminAlertEvent(alertOf(AdminAlertType.RETURN_REFUND_ABANDONED, returnRequest.getOrder(),
                        returnRequest, ReturnRefundUtils.outstandingRefund(returnRequest.getOrder(), returnRequest),
                        returnRequest.getRefundAttempts(), returnRequest.getRefundLastError())));
            }
        } else {
            log.warn("Return {}: refund request failed (attempt {} of {}), retried by RETURNS_UPDATE_JOB: {}",
                    returnRequest.getUuid(), returnRequest.getRefundAttempts(), maxAttempts, returnRequest.getRefundLastError());
        }
    }
}
