package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.services.core.ReturnRefundService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Step 3 of {@code RETURNS_UPDATE_JOB}, the safety net of the refunds of accepted returns:
 * <ol>
 *     <li>a return {@code ACCEPTED} for more than {@code cybertech.returns.refund-retry-delay} whose
 *     refund Stripe has not accepted (the AFTER_COMMIT request failed or never ran) is requested
 *     again, under the same idempotency key ({@code return-<returnUuid>}): Stripe never refunds it
 *     twice. After {@code cybertech.returns.refund-max-attempts} failures it is left alone (ERROR log,
 *     to refund by hand);</li>
 *     <li>a refund Stripe accepted as {@code SUCCESS} more than {@code cybertech.returns.refund-confirmation-delay}
 *     ago without its {@code charge.refunded} (webhook lost, {@code stripe listen} stopped) is
 *     confirmed locally: the return becomes {@code REFUNDED} as the webhook would have done. Stripe
 *     is not called again for it: past Stripe's 24 h idempotency window a new call with the same key
 *     would create a second refund.</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RetryReturnRefundsTasklet extends BaseTasklet {

    private final ReturnRequestRepository returnRequestRepository;
    private final ReturnRefundService returnRefundService;

    @Value("${cybertech.returns.refund-retry-delay:5m}")
    private Duration retryDelay;

    @Value("${cybertech.returns.refund-max-attempts:5}")
    private int maxAttempts;

    @Value("${cybertech.returns.refund-confirmation-delay:1h}")
    private Duration confirmationDelay;

    @Override
    public RepeatStatus execute(final StepContribution stepContribution, final StepArguments stepArguments) {
        final LocalDateTime now = LocalDateTime.now();
        final List<UUID> unrequested = returnRequestRepository.findUnrequestedRefundUuids(now.minus(retryDelay), maxAttempts);
        final long requested = unrequested.stream().filter(returnRefundService::requestRefund).count();

        final List<UUID> unconfirmedOrders = returnRequestRepository.findOrderUuidsOfUnconfirmedRefunds(now.minus(confirmationDelay));
        final int confirmed = unconfirmedOrders.stream().mapToInt(returnRefundService::confirmSucceededRefunds).sum();
        if (confirmed > 0) {
            log.warn("RetryReturnRefundsTasklet: {} return refund(s) confirmed without their charge.refunded webhook", confirmed);
        }

        stepContribution.setExitStatus(ExitStatus.COMPLETED);
        log.info("RetryReturnRefundsTasklet finished: {} of {} refund(s) requested again, {} confirmed", requested, unrequested.size(), confirmed);
        return RepeatStatus.FINISHED;
    }
}
