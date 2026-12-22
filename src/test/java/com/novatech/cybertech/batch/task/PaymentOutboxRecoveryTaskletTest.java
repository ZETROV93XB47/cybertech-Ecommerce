package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.OutboxStatus;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.PaymentEntityBuilder;
import com.novatech.cybertech.repositories.PaymentAttemptRepository;
import com.novatech.cybertech.repositories.PaymentOutboxRepository;
import com.novatech.cybertech.services.core.PaymentOutboxService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Unit tests for {@link PaymentOutboxRecoveryTasklet}. */
@ExtendWith(MockitoExtension.class)
class PaymentOutboxRecoveryTaskletTest {

    @Mock
    private PaymentOutboxRepository outboxRepository;

    @Mock
    private PaymentAttemptRepository paymentAttemptRepository;

    @Mock
    private PaymentOutboxService paymentOutboxService;

    @InjectMocks
    private PaymentOutboxRecoveryTasklet tasklet;

    private StepContribution stepContribution;
    private BaseTasklet.StepArguments stepArguments;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(tasklet, "graceDelay", Duration.ofMinutes(1));
        ReflectionTestUtils.setField(tasklet, "batchSize", 50);
        final JobExecution jobExecution = new JobExecution(1L, new JobInstance(1L, "PAYMENT_OUTBOX_RECOVERY_JOB"), new JobParameters());
        final StepExecution stepExecution = new StepExecution("paymentOutboxRecoveryStep", jobExecution);
        stepContribution = new StepContribution(stepExecution);
        stepArguments = new BaseTasklet.StepArguments("PAYMENT_OUTBOX_RECOVERY_JOB", LocalDateTime.now(), new JobParameters(), stepExecution);
    }

    private static PaymentEntity capturedPaymentOfUnpaidOrder() {
        final OrderEntity order = OrderEntityBuilder.aValidOrderBuilder().uuid(UUID.randomUUID()).status(OrderStatus.AWAITING_PAYMENT).build();
        return PaymentEntityBuilder.aValidPaymentBuilder().orderEntity(order).stripePaymentID("pi_" + UUID.randomUUID()).status(PaymentAttemptStatus.SUCCESS).build();
    }

    @Test
    void appliesEveryDuePendingRow_dueMeansNextAttemptAtPassed() {
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();
        when(outboxRepository.findDueUuids(eq(OutboxStatus.PENDING), any(LocalDateTime.class), any(Pageable.class))).thenReturn(List.of(first, second));

        final RepeatStatus status = tasklet.execute(stepContribution, stepArguments);

        final ArgumentCaptor<LocalDateTime> now = ArgumentCaptor.forClass(LocalDateTime.class);
        final ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(outboxRepository).findDueUuids(eq(OutboxStatus.PENDING), now.capture(), page.capture());
        assertThat(now.getValue()).isCloseTo(LocalDateTime.now(), within(5, ChronoUnit.SECONDS));
        assertThat(page.getValue().getPageSize()).isEqualTo(50);
        verify(paymentOutboxService).process(first);
        verify(paymentOutboxService).process(second);
        assertThat(status).isEqualTo(RepeatStatus.FINISHED);
        assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    }

    @Test
    void oneRowFailing_neverBlocksTheOthers() {
        final UUID conflicting = UUID.randomUUID();
        final UUID broken = UUID.randomUUID();
        final UUID healthy = UUID.randomUUID();
        when(outboxRepository.findDueUuids(eq(OutboxStatus.PENDING), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(conflicting, broken, healthy));
        doThrow(new OptimisticLockingFailureException("race")).when(paymentOutboxService).process(conflicting);
        doThrow(new IllegalStateException("db down")).when(paymentOutboxService).process(broken);

        tasklet.execute(stepContribution, stepArguments);

        verify(paymentOutboxService).process(healthy);
        assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    }

    @Test
    void backfill_looksForCapturedPaymentsOfUnpaidOrdersOlderThanTheGraceDelay() {
        tasklet.execute(stepContribution, stepArguments);

        @SuppressWarnings("unchecked")
        final ArgumentCaptor<Collection<OrderStatus>> statuses = ArgumentCaptor.forClass(Collection.class);
        final ArgumentCaptor<LocalDateTime> before = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(paymentAttemptRepository).findCapturedPaymentsOfUnpaidOrders(statuses.capture(), before.capture(), any(Pageable.class));
        assertThat(statuses.getValue()).containsExactlyInAnyOrder(OrderStatus.AWAITING_PAYMENT, OrderStatus.PAYMENT_FAILED);
        assertThat(before.getValue()).isCloseTo(LocalDateTime.now().minusMinutes(1), within(5, ChronoUnit.SECONDS));
        verifyNoInteractions(paymentOutboxService);
    }

    @Test
    void backfill_recoversEachStuckOrder_evenWhenOneFails() {
        final PaymentEntity broken = capturedPaymentOfUnpaidOrder();
        final PaymentEntity healthy = capturedPaymentOfUnpaidOrder();
        when(paymentAttemptRepository.findCapturedPaymentsOfUnpaidOrders(anyCollection(), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(broken, healthy));
        doThrow(new IllegalStateException("boom")).when(paymentOutboxService).recoverCapturedPayment(broken);

        tasklet.execute(stepContribution, stepArguments);

        verify(paymentOutboxService).recoverCapturedPayment(healthy);
        assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    }
}
