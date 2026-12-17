package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.services.core.ReturnRefundService;
import com.novatech.cybertech.services.core.ReturnRefundTransactionalDelegate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * See {@link ReturnRefundService}. Not transactional itself: each unit of work is one transaction
 * of {@link ReturnRefundTransactionalDelegate}, so a failed request has rolled back (its refund row
 * included, the next attempt reuses the same key) before the failure is recorded.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReturnRefundServiceImp implements ReturnRefundService {

    private final ReturnRefundTransactionalDelegate refundDelegate;

    @Override
    public boolean requestRefund(final UUID returnUuid) {
        try {
            return refundDelegate.requestWithinTransaction(returnUuid);
        } catch (RuntimeException e) {
            log.warn("Return {}: refund request failed: {}", returnUuid, e.getMessage(), e);
            try {
                refundDelegate.recordFailureWithinTransaction(returnUuid, e.getClass().getSimpleName() + ": " + e.getMessage());
            } catch (RuntimeException recordFailure) {
                log.error("Return {}: the refund failure could not be recorded", returnUuid, recordFailure);
            }
            return false;
        }
    }

    @Override
    public int confirmSucceededRefunds(final UUID orderUuid) {
        try {
            return refundDelegate.confirmSucceededRefundsWithinTransaction(orderUuid);
        } catch (RuntimeException e) {
            log.warn("Order {}: refunded returns could not be confirmed, retried on the next run: {}", orderUuid, e.getMessage(), e);
            return 0;
        }
    }
}
