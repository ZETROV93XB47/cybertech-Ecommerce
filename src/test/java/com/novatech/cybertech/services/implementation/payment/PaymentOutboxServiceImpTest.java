package com.novatech.cybertech.services.implementation.payment;

import com.novatech.cybertech.dto.request.stripe.StripeWebhookEventDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.entities.enums.PaymentOutboxEventType;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.PaymentEntityBuilder;
import com.novatech.cybertech.fixtures.dto.PaymentDtoFixtures;
import com.novatech.cybertech.services.core.PaymentOutboxTransactionalDelegate;
import com.novatech.cybertech.services.implementation.PaymentOutboxServiceImp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit tests for {@link PaymentOutboxServiceImp}: orchestration of the transactional units of work. */
@ExtendWith(MockitoExtension.class)
class PaymentOutboxServiceImpTest {

    @Mock
    private PaymentOutboxTransactionalDelegate outboxDelegate;

    @InjectMocks
    private PaymentOutboxServiceImp service;

    @Test
    void recordPending_delegatesInTheCallerTransaction() {
        final StripeWebhookEventDto event = PaymentDtoFixtures.aValidPaymentSucceededEvent();
        final UUID rowUuid = UUID.randomUUID();
        when(outboxDelegate.recordPendingWithinTransaction(PaymentOutboxEventType.SUCCEEDED, "evt_1", event)).thenReturn(rowUuid);

        assertThat(service.recordPending(PaymentOutboxEventType.SUCCEEDED, "evt_1", event)).isEqualTo(rowUuid);
    }

    @Test
    void process_appliesTheRow() {
        final UUID rowUuid = UUID.randomUUID();

        service.process(rowUuid);

        verify(outboxDelegate).applyWithinTransaction(rowUuid);
        verify(outboxDelegate, never()).recordFailureWithinTransaction(any(), anyString());
    }

    @Test
    void process_failureIsRecordedInANewTransactionNotRethrown() {
        final UUID rowUuid = UUID.randomUUID();
        doThrow(new IllegalStateException("order gone")).when(outboxDelegate).applyWithinTransaction(rowUuid);

        service.process(rowUuid);

        verify(outboxDelegate).recordFailureWithinTransaction(eq(rowUuid), startsWith("IllegalStateException: order gone"));
    }

    @Test
    void process_optimisticLockConflictIsRethrownForAnImmediateRetry() {
        final UUID rowUuid = UUID.randomUUID();
        doThrow(new OptimisticLockingFailureException("race")).when(outboxDelegate).applyWithinTransaction(rowUuid);

        assertThatThrownBy(() -> service.process(rowUuid)).isInstanceOf(OptimisticLockingFailureException.class);

        verify(outboxDelegate, never()).recordFailureWithinTransaction(any(), anyString());
    }

    @Test
    void recoverCapturedPayment_recordsABackfillRowThenAppliesIt() {
        final OrderEntity order = OrderEntityBuilder.aValidOrderBuilder().uuid(UUID.randomUUID()).status(OrderStatus.AWAITING_PAYMENT).build();
        final PaymentEntity payment = PaymentEntityBuilder.aValidPaymentBuilder()
                .orderEntity(order).stripePaymentID("pi_stuck").status(PaymentAttemptStatus.SUCCESS).build();
        final UUID rowUuid = UUID.randomUUID();
        when(outboxDelegate.recordBackfillWithinTransaction(order.getUuid().toString(), "pi_stuck")).thenReturn(rowUuid);

        service.recoverCapturedPayment(payment);

        verify(outboxDelegate).applyWithinTransaction(rowUuid);
    }
}
