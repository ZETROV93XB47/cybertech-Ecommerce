package com.novatech.cybertech.services.implementation.payment;

import com.novatech.cybertech.dto.request.stripe.StripeWebhookEventDto;
import com.novatech.cybertech.entities.PaymentOutboxEntity;
import com.novatech.cybertech.entities.enums.OutboxStatus;
import com.novatech.cybertech.entities.enums.PaymentOutboxEventType;
import com.novatech.cybertech.events.PaymentFailedEvent;
import com.novatech.cybertech.events.PaymentRefundedEvent;
import com.novatech.cybertech.events.PaymentSucceededEvent;
import com.novatech.cybertech.fixtures.dto.PaymentDtoFixtures;
import com.novatech.cybertech.repositories.PaymentOutboxRepository;
import com.novatech.cybertech.services.core.OrderPaymentConfirmationTransactionalDelegate;
import com.novatech.cybertech.services.implementation.PaymentOutboxTransactionalDelegateImp;
import com.novatech.cybertech.utils.OrderPaymentUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static com.novatech.cybertech.constants.CyberTechAppConstants.STRIPE_METADATA_ORDER_UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Unit tests for {@link PaymentOutboxTransactionalDelegateImp}. */
@ExtendWith(MockitoExtension.class)
class PaymentOutboxTransactionalDelegateImpTest {

    private static final String STRIPE_EVENT_ID = "evt_outbox_unit";
    private static final String PAYMENT_INTENT_ID = "pi_outbox_unit";
    private static final int MAX_ATTEMPTS = 3;

    @Mock
    private PaymentOutboxRepository outboxRepository;

    @Mock
    private OrderPaymentConfirmationTransactionalDelegate paymentConfirmationDelegate;

    @InjectMocks
    private PaymentOutboxTransactionalDelegateImp delegate;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(delegate, "graceDelay", Duration.ofMinutes(1));
        ReflectionTestUtils.setField(delegate, "maxAttempts", MAX_ATTEMPTS);
        ReflectionTestUtils.setField(delegate, "retryBackoff", Duration.ofMinutes(1));
        ReflectionTestUtils.setField(delegate, "maxRetryBackoff", Duration.ofMinutes(3));
    }

    private static PaymentOutboxEntity row(final PaymentOutboxEventType type, final OutboxStatus status, final int attempts) {
        return PaymentOutboxEntity.builder()
                .uuid(UUID.randomUUID())
                .eventType(type)
                .status(status)
                .stripeEventId(STRIPE_EVENT_ID)
                .stripeObjectId(PAYMENT_INTENT_ID)
                .orderUuid(UUID.randomUUID().toString())
                .attempts(attempts)
                .nextAttemptAt(LocalDateTime.now())
                .build();
    }

    private PaymentOutboxEntity captureSaved() {
        final ArgumentCaptor<PaymentOutboxEntity> captor = ArgumentCaptor.forClass(PaymentOutboxEntity.class);
        verify(outboxRepository).save(captor.capture());
        return captor.getValue();
    }

    private void stubSaveReturnsArgument() {
        when(outboxRepository.save(any(PaymentOutboxEntity.class))).thenAnswer(invocation -> {
            final PaymentOutboxEntity saved = invocation.getArgument(0);
            saved.prePersist();
            return saved;
        });
    }

    @Nested
    @DisplayName("recordPendingWithinTransaction / recordBackfillWithinTransaction")
    class Record {

        @Test
        @DisplayName("records a PENDING row with the event id, data.object.id, order uuid and the grace delay")
        void recordsPendingRowFromTheWebhookEvent() {
            stubSaveReturnsArgument();
            final StripeWebhookEventDto event = PaymentDtoFixtures.aValidPaymentSucceededEvent();

            final UUID uuid = delegate.recordPendingWithinTransaction(PaymentOutboxEventType.SUCCEEDED, STRIPE_EVENT_ID, event);

            final PaymentOutboxEntity saved = captureSaved();
            assertThat(uuid).isEqualTo(saved.getUuid()).isNotNull();
            assertThat(saved.getEventType()).isEqualTo(PaymentOutboxEventType.SUCCEEDED);
            assertThat(saved.getStatus()).isEqualTo(OutboxStatus.PENDING);
            assertThat(saved.getStripeEventId()).isEqualTo(STRIPE_EVENT_ID);
            assertThat(saved.getStripeObjectId()).isEqualTo(OrderPaymentUtils.extractPaymentIntentId(event));
            assertThat(saved.getOrderUuid()).isEqualTo(OrderPaymentUtils.extractMetadata(event, STRIPE_METADATA_ORDER_UUID));
            assertThat(saved.getAttempts()).isZero();
            assertThat(saved.getNextAttemptAt()).isCloseTo(LocalDateTime.now().plusMinutes(1), within(5, ChronoUnit.SECONDS));
        }

        @Test
        @DisplayName("joins the webhook transaction (MANDATORY): the row commits with the payment change or not at all")
        void recordPendingIsMandatoryPropagation() throws NoSuchMethodException {
            final Transactional tx = PaymentOutboxTransactionalDelegateImp.class
                    .getMethod("recordPendingWithinTransaction", PaymentOutboxEventType.class, String.class, StripeWebhookEventDto.class)
                    .getAnnotation(Transactional.class);
            assertThat(tx.propagation()).isEqualTo(Propagation.MANDATORY);
        }

        @Test
        @DisplayName("a backfill row is SUCCEEDED, keyed backfill_<pi> so a payment is recovered once")
        void recordsBackfillRow() {
            stubSaveReturnsArgument();
            final String orderUuid = UUID.randomUUID().toString();

            delegate.recordBackfillWithinTransaction(orderUuid, PAYMENT_INTENT_ID);

            final PaymentOutboxEntity saved = captureSaved();
            assertThat(saved.getEventType()).isEqualTo(PaymentOutboxEventType.SUCCEEDED);
            assertThat(saved.getStatus()).isEqualTo(OutboxStatus.PENDING);
            assertThat(saved.getStripeEventId()).isEqualTo("backfill_" + PAYMENT_INTENT_ID);
            assertThat(saved.getStripeObjectId()).isEqualTo(PAYMENT_INTENT_ID);
            assertThat(saved.getOrderUuid()).isEqualTo(orderUuid);
        }
    }

    @Nested
    @DisplayName("applyWithinTransaction")
    class Apply {

        @Test
        @DisplayName("SUCCEEDED: rebuilt event carries order uuid + PaymentIntent id; row DONE in the same transaction")
        void succeededRowIsAppliedThenDone() {
            final PaymentOutboxEntity row = row(PaymentOutboxEventType.SUCCEEDED, OutboxStatus.PENDING, 0);
            when(outboxRepository.lockByUuid(row.getUuid())).thenReturn(Optional.of(row));

            delegate.applyWithinTransaction(row.getUuid());

            final ArgumentCaptor<PaymentSucceededEvent> captor = ArgumentCaptor.forClass(PaymentSucceededEvent.class);
            verify(paymentConfirmationDelegate).handlePaymentSuccessWithinTransaction(captor.capture());
            final StripeWebhookEventDto rebuilt = captor.getValue().getStripeEvent();
            assertThat(OrderPaymentUtils.extractMetadata(rebuilt, STRIPE_METADATA_ORDER_UUID)).isEqualTo(row.getOrderUuid());
            assertThat(OrderPaymentUtils.extractPaymentIntentId(rebuilt)).isEqualTo(PAYMENT_INTENT_ID);
            assertThat(row.getStatus()).isEqualTo(OutboxStatus.DONE);
            assertThat(row.getProcessedAt()).isNotNull();
            verify(outboxRepository).save(row);
        }

        @Test
        @DisplayName("FAILED row goes to handlePaymentFailedWithinTransaction")
        void failedRowIsApplied() {
            final PaymentOutboxEntity row = row(PaymentOutboxEventType.FAILED, OutboxStatus.PENDING, 0);
            when(outboxRepository.lockByUuid(row.getUuid())).thenReturn(Optional.of(row));

            delegate.applyWithinTransaction(row.getUuid());

            verify(paymentConfirmationDelegate).handlePaymentFailedWithinTransaction(any(PaymentFailedEvent.class));
            assertThat(row.getStatus()).isEqualTo(OutboxStatus.DONE);
        }

        @Test
        @DisplayName("REFUNDED row goes to handleRefundWithinTransaction")
        void refundedRowIsApplied() {
            final PaymentOutboxEntity row = row(PaymentOutboxEventType.REFUNDED, OutboxStatus.PENDING, 0);
            when(outboxRepository.lockByUuid(row.getUuid())).thenReturn(Optional.of(row));

            delegate.applyWithinTransaction(row.getUuid());

            verify(paymentConfirmationDelegate).handleRefundWithinTransaction(any(PaymentRefundedEvent.class));
            assertThat(row.getStatus()).isEqualTo(OutboxStatus.DONE);
        }

        @Test
        @DisplayName("a row already DONE (listener / job race) is not applied again")
        void doneRowIsNotAppliedAgain() {
            final PaymentOutboxEntity row = row(PaymentOutboxEventType.SUCCEEDED, OutboxStatus.DONE, 0);
            when(outboxRepository.lockByUuid(row.getUuid())).thenReturn(Optional.of(row));

            delegate.applyWithinTransaction(row.getUuid());

            verifyNoInteractions(paymentConfirmationDelegate);
            verify(outboxRepository, never()).save(any());
        }

        @Test
        @DisplayName("a FAILED (given up) row is not applied")
        void failedStatusRowIsNotApplied() {
            final PaymentOutboxEntity row = row(PaymentOutboxEventType.SUCCEEDED, OutboxStatus.FAILED, MAX_ATTEMPTS);
            when(outboxRepository.lockByUuid(row.getUuid())).thenReturn(Optional.of(row));

            delegate.applyWithinTransaction(row.getUuid());

            verifyNoInteractions(paymentConfirmationDelegate);
        }

        @Test
        @DisplayName("an unknown row is ignored")
        void unknownRowIsIgnored() {
            final UUID uuid = UUID.randomUUID();
            when(outboxRepository.lockByUuid(uuid)).thenReturn(Optional.empty());

            delegate.applyWithinTransaction(uuid);

            verifyNoInteractions(paymentConfirmationDelegate);
            verify(outboxRepository, never()).save(any());
        }

        @Test
        @DisplayName("a delegate failure propagates and the row is NOT marked DONE (the transaction rolls back)")
        void delegateFailureLeavesRowPending() {
            final PaymentOutboxEntity row = row(PaymentOutboxEventType.SUCCEEDED, OutboxStatus.PENDING, 0);
            when(outboxRepository.lockByUuid(row.getUuid())).thenReturn(Optional.of(row));
            doThrow(new IllegalStateException("boom")).when(paymentConfirmationDelegate).handlePaymentSuccessWithinTransaction(any());

            assertThatThrownBy(() -> delegate.applyWithinTransaction(row.getUuid())).isInstanceOf(IllegalStateException.class);

            assertThat(row.getStatus()).isEqualTo(OutboxStatus.PENDING);
            verify(outboxRepository, never()).save(any());
        }

        @Test
        @DisplayName("each unit of work is its own transaction (REQUIRES_NEW), one per row")
        void applyAndFailureRunInTheirOwnTransaction() throws NoSuchMethodException {
            assertThat(PaymentOutboxTransactionalDelegateImp.class.getMethod("applyWithinTransaction", UUID.class)
                    .getAnnotation(Transactional.class).propagation()).isEqualTo(Propagation.REQUIRES_NEW);
            assertThat(PaymentOutboxTransactionalDelegateImp.class.getMethod("recordFailureWithinTransaction", UUID.class, String.class)
                    .getAnnotation(Transactional.class).propagation()).isEqualTo(Propagation.REQUIRES_NEW);
            assertThat(PaymentOutboxTransactionalDelegateImp.class.getMethod("recordBackfillWithinTransaction", String.class, String.class)
                    .getAnnotation(Transactional.class).propagation()).isEqualTo(Propagation.REQUIRES_NEW);
        }
    }

    @Nested
    @DisplayName("recordFailureWithinTransaction")
    class RecordFailure {

        @Test
        @DisplayName("first failure: attempts 1, lastError, retried after retryBackoff")
        void firstFailureBacksOff() {
            final PaymentOutboxEntity row = row(PaymentOutboxEventType.SUCCEEDED, OutboxStatus.PENDING, 0);
            when(outboxRepository.lockByUuid(row.getUuid())).thenReturn(Optional.of(row));

            delegate.recordFailureWithinTransaction(row.getUuid(), "boom");

            assertThat(row.getAttempts()).isEqualTo(1);
            assertThat(row.getLastError()).isEqualTo("boom");
            assertThat(row.getStatus()).isEqualTo(OutboxStatus.PENDING);
            assertThat(row.getNextAttemptAt()).isCloseTo(LocalDateTime.now().plusMinutes(1), within(5, ChronoUnit.SECONDS));
            verify(outboxRepository).save(row);
        }

        @Test
        @DisplayName("the backoff doubles, capped at maxRetryBackoff")
        void backoffDoublesUpToTheCap() {
            ReflectionTestUtils.setField(delegate, "maxAttempts", 10);
            final PaymentOutboxEntity second = row(PaymentOutboxEventType.SUCCEEDED, OutboxStatus.PENDING, 1);
            final PaymentOutboxEntity fifth = row(PaymentOutboxEventType.SUCCEEDED, OutboxStatus.PENDING, 4);
            when(outboxRepository.lockByUuid(second.getUuid())).thenReturn(Optional.of(second));
            when(outboxRepository.lockByUuid(fifth.getUuid())).thenReturn(Optional.of(fifth));

            delegate.recordFailureWithinTransaction(second.getUuid(), "boom");
            delegate.recordFailureWithinTransaction(fifth.getUuid(), "boom");

            assertThat(second.getNextAttemptAt()).isCloseTo(LocalDateTime.now().plusMinutes(2), within(5, ChronoUnit.SECONDS));
            assertThat(fifth.getNextAttemptAt()).isCloseTo(LocalDateTime.now().plusMinutes(3), within(5, ChronoUnit.SECONDS));
        }

        @Test
        @DisplayName("the N-th failure flips the row FAILED (dead letter)")
        void lastAttemptFlipsFailed() {
            final PaymentOutboxEntity row = row(PaymentOutboxEventType.SUCCEEDED, OutboxStatus.PENDING, MAX_ATTEMPTS - 1);
            when(outboxRepository.lockByUuid(row.getUuid())).thenReturn(Optional.of(row));

            delegate.recordFailureWithinTransaction(row.getUuid(), "x".repeat(1500));

            assertThat(row.getStatus()).isEqualTo(OutboxStatus.FAILED);
            assertThat(row.getAttempts()).isEqualTo(MAX_ATTEMPTS);
            assertThat(row.getLastError()).hasSize(1000);
        }

        @Test
        @DisplayName("a row no longer PENDING (applied meanwhile) is left untouched")
        void nonPendingRowIsUntouched() {
            final PaymentOutboxEntity row = row(PaymentOutboxEventType.SUCCEEDED, OutboxStatus.DONE, 0);
            when(outboxRepository.lockByUuid(row.getUuid())).thenReturn(Optional.of(row));

            delegate.recordFailureWithinTransaction(row.getUuid(), "boom");

            assertThat(row.getAttempts()).isZero();
            verify(outboxRepository, never()).save(any());
        }
    }
}
