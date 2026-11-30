package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.OutboxStatus;
import com.novatech.cybertech.repositories.PaymentAttemptRepository;
import com.novatech.cybertech.repositories.PaymentOutboxRepository;
import com.novatech.cybertech.services.core.PaymentOutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Crash recovery of the payment outbox, in two passes:
 * <ol>
 *   <li>PENDING rows whose {@code nextAttemptAt} has come (the grace delay left to the
 *       AFTER_COMMIT listener, or the backoff after a failure) are applied through
 *       {@link PaymentOutboxService#process}, one transaction per row; a failure is recorded on
 *       its row and never blocks the others.</li>
 *   <li>Backfill: orders still AWAITING_PAYMENT / PAYMENT_FAILED whose latest payment is SUCCESS
 *       since longer than the grace delay, with no SUCCEEDED outbox row for it (left stuck before
 *       the outbox existed, or webhook never delivered), are moved to PAID through the same path
 *       ({@link PaymentOutboxService#recoverCapturedPayment}, WARN log per order).</li>
 * </ol>
 *
 * <p>Same structure as {@link KeycloakOutboxReconciliationTasklet} (bounded pages, per-row error
 * isolation) and {@link ReceiveApprovedReturnsTasklet} (an optimistic-lock conflict is left to
 * the next run).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentOutboxRecoveryTasklet extends BaseTasklet {

    /** Orders whose captured payment can still be applied (OrderPaymentConfirmationTransactionalDelegateImp). */
    private static final Set<OrderStatus> UNPAID_ORDER_STATUSES = EnumSet.of(OrderStatus.AWAITING_PAYMENT, OrderStatus.PAYMENT_FAILED);

    private final PaymentOutboxRepository outboxRepository;
    private final PaymentAttemptRepository paymentAttemptRepository;
    private final PaymentOutboxService paymentOutboxService;

    /** Same delay as the one given to a new row (PaymentOutboxTransactionalDelegateImp): the webhook may still be on its way. */
    @Value("${cybertech.payment.outbox.grace-delay:1m}")
    private Duration graceDelay;

    @Value("${cybertech.payment.outbox.batch-size:50}")
    private int batchSize;

    @Override
    public RepeatStatus execute(final StepContribution stepContribution, final StepArguments stepArguments) {
        final LocalDateTime now = LocalDateTime.now();

        final List<UUID> dueRows = outboxRepository.findDueUuids(OutboxStatus.PENDING, now, PageRequest.ofSize(batchSize));
        dueRows.forEach(outboxUuid -> safely(outboxUuid, () -> paymentOutboxService.process(outboxUuid)));

        final List<PaymentEntity> capturedPayments = paymentAttemptRepository.findCapturedPaymentsOfUnpaidOrders(
                UNPAID_ORDER_STATUSES, now.minus(graceDelay), PageRequest.ofSize(batchSize));
        capturedPayments.forEach(payment -> safely(payment.getOrderEntity().getUuid(),
                () -> paymentOutboxService.recoverCapturedPayment(payment)));

        log.info("PaymentOutboxRecoveryTasklet finished: {} pending outbox row(s), {} order(s) stuck unpaid with a captured payment",
                dueRows.size(), capturedPayments.size());
        stepContribution.setExitStatus(ExitStatus.COMPLETED);
        return RepeatStatus.FINISHED;
    }

    private static void safely(final UUID uuid, final Runnable work) {
        try {
            work.run();
        } catch (OptimisticLockingFailureException e) {
            log.debug("{} changed concurrently, payment outcome retried on the next run", uuid);
        } catch (Exception e) {
            log.error("Error recovering payment outcome {}, moving on to the next one", uuid, e);
        }
    }
}
