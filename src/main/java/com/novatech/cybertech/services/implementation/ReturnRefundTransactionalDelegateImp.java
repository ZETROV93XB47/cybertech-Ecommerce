package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.entities.valueObjects.Money;
import com.novatech.cybertech.events.ReturnRefundedEvent;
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
            final String key = ReturnRefundUtils.idempotencyKey(returnRequest.getUuid(), payment, i == 0);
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
        log.info("Return {}: refund of {} requested ({} payment refund(s))", returnUuid, returnRequest.getRefundAmount(), refunds.size());
        if (returnRequest.getRefundAmount() == null || returnRequest.getRefundAmount().signum() == 0) {
            // Nothing was sent to Stripe, so no charge.refunded will ever confirm it.
            confirm(order, ReturnRefundTransactionalDelegateImp::isSucceededRefund);
        }
        return true;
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
            returnRequest.setStatus(ReturnStatus.REFUNDED);
            returnRequest.setRefundedAt(now);
            order.setReturnedAmount((order.getReturnedAmount() != null ? order.getReturnedAmount() : BigDecimal.ZERO)
                    .add(returnRequest.getRefundAmount() != null ? returnRequest.getRefundAmount() : BigDecimal.ZERO));
            eventPublisher.publishEvent(new ReturnRefundedEvent(ReturnEventUtils.toEventDto(returnRequest)));
            log.info("Return {} of order {} refunded ({})", returnRequest.getUuid(), order.getUuid(), returnRequest.getRefundAmount());
        });
        returnRequestRepository.saveAll(confirmed);
        // A total return closes the order; a partial one leaves it DELIVERED.
        if (confirmed.stream().anyMatch(ReturnRequestEntity::isTotalReturn)) {
            order.setStatus(OrderStatus.RETURNED);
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
        returnRequest.setRefundLastError(error == null ? null : error.substring(0, Math.min(error.length(), MAX_ERROR_LENGTH)));
        if (returnRequest.getRefundAttempts() >= maxAttempts) {
            log.error("Return {}: refund request failed {} time(s), giving up — refund {} by hand (order {}). Last error: {}",
                    returnRequest.getUuid(), returnRequest.getRefundAttempts(), returnRequest.getRefundAmount(),
                    returnRequest.getOrder().getUuid(), returnRequest.getRefundLastError());
        } else {
            log.warn("Return {}: refund request failed (attempt {} of {}), retried by RETURNS_UPDATE_JOB: {}",
                    returnRequest.getUuid(), returnRequest.getRefundAttempts(), maxAttempts, returnRequest.getRefundLastError());
        }
    }
}
