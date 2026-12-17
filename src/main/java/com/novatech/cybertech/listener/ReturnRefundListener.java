package com.novatech.cybertech.listener;

import com.novatech.cybertech.events.ReturnAcceptedEvent;
import com.novatech.cybertech.services.core.ReturnRefundService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Requests the Stripe refund of a return once its acceptance (refund amount, restock, loyalty)
 * is committed: Stripe is never called inside the settlement transaction.
 *
 * <p>Synchronous on purpose (no {@code @Async}): the request is quick, never throws
 * ({@link ReturnRefundService#requestRefund} records a failure for {@code RetryReturnRefundsTasklet}),
 * and the admin call or the auto-inspection step ends with the refund already requested.
 * The delegate it calls runs in a new transaction ({@code REQUIRES_NEW}), as required in AFTER_COMMIT.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReturnRefundListener {

    private final ReturnRefundService returnRefundService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReturnAccepted(final ReturnAcceptedEvent event) {
        final var returnUuid = event.getReturnEventDto().getReturnUuid();
        log.info("Return {} accepted: requesting its refund", returnUuid);
        returnRefundService.requestRefund(returnUuid);
    }
}
