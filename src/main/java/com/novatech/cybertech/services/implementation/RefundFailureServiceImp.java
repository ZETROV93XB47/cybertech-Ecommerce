package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.data.AdminAlertDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.enums.AdminAlertType;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.entities.enums.TransactionType;
import com.novatech.cybertech.events.AdminAlertEvent;
import com.novatech.cybertech.exceptions.OrderNotFoundException;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.PaymentAttemptRepository;
import com.novatech.cybertech.services.core.RefundFailureService;
import com.novatech.cybertech.services.core.ReturnRefundTransactionalDelegate;
import com.novatech.cybertech.utils.OrderPaymentUtils;
import com.novatech.cybertech.utils.ReturnRefundUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/** See {@link RefundFailureService}. */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefundFailureServiceImp implements RefundFailureService {

    private static final String UNKNOWN_REASON = "unknown";

    private final PaymentAttemptRepository attemptRepository;
    private final OrderRepository orderRepository;
    private final ReturnRefundTransactionalDelegate returnRefundDelegate;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public boolean handleRefundFailed(final String stripeRefundId, final String failureReason, final String stripeEventId) {
        final Optional<PaymentEntity> found = stripeRefundId == null ? Optional.empty() : attemptRepository.findByStripePaymentID(stripeRefundId);
        if (found.isEmpty()) {
            return false;
        }
        final PaymentEntity refund = found.get();
        if (refund.getTransactionType() != TransactionType.REFUND) {
            log.warn("refund.failed for {} which is not a REFUND row ({}) — ignored", stripeRefundId, refund.getTransactionType());
            return true;
        }
        if (OrderPaymentUtils.isRejected(refund)) {
            log.info("Refund {} already {} — duplicate or late refund.failed ignored", stripeRefundId, refund.getStatus());
            return true;
        }
        final UUID orderUuid = refund.getOrderEntity().getUuid();
        final OrderEntity order = orderRepository.lockByUuid(orderUuid)
                .orElseThrow(() -> new OrderNotFoundException("Order " + orderUuid + " of the failed refund " + stripeRefundId + " not found"));
        refund.setStatus(PaymentAttemptStatus.FAILED);
        refund.setProviderEventId(stripeEventId);
        attemptRepository.save(refund);

        final String reason = failureReason != null ? failureReason : UNKNOWN_REASON;
        final Optional<UUID> returnUuid = ReturnRefundUtils.returnUuidOf(refund);
        final boolean reopened = returnUuid
                .map(uuid -> returnRefundDelegate.reopenFailedRefundWithinTransaction(order, uuid, reason))
                .orElse(false);
        if (!reopened) {
            log.error("Order {}: refund {} of {} failed at the bank after Stripe accepted it ({}) — refund the customer by hand",
                    orderUuid, stripeRefundId, refund.getAmount(), reason);
            eventPublisher.publishEvent(new AdminAlertEvent(AdminAlertDto.builder()
                    .type(AdminAlertType.ORDER_REFUND_FAILED)
                    .orderUuid(orderUuid)
                    .returnUuid(returnUuid.orElse(null))
                    .customerEmail(order.getUserEntity() != null ? order.getUserEntity().getEmail() : null)
                    .amount(refund.getAmount() != null ? refund.getAmount().getAmount() : null)
                    .error(reason)
                    .occurredAt(LocalDateTime.now())
                    .build()));
        }
        return true;
    }
}
