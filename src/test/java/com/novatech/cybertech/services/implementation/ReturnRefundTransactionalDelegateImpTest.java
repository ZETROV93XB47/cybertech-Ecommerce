package com.novatech.cybertech.services.implementation;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.novatech.cybertech.entities.enums.RefundMethod;
import com.novatech.cybertech.exceptions.ReturnRequestNotFoundException;
import com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.entities.enums.ReturnReason;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.entities.enums.TransactionType;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.entities.valueObjects.Money;
import com.novatech.cybertech.events.AdminAlertEvent;
import com.novatech.cybertech.events.ReturnRefundFailedEvent;
import com.novatech.cybertech.events.ReturnRefundedEvent;
import com.novatech.cybertech.entities.enums.AdminAlertType;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.PaymentEntityBuilder;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.services.core.PaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReturnRefundTransactionalDelegateImpTest {

    private static final int MAX_ATTEMPTS = 3;

    @Mock private ReturnRequestRepository returnRequestRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private PaymentService paymentService;
    @Mock private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private ReturnRefundTransactionalDelegateImp delegate;

    private OrderEntity order;
    private PaymentEntity payment;
    private ReturnRequestEntity returnRequest;
    private List<ReturnRequestEntity> returnsOfTheOrder;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(delegate, "maxAttempts", MAX_ATTEMPTS);
        order = OrderEntityBuilder.aValidOrderBuilder().id(100L).status(OrderStatus.DELIVERED).build();
        payment = captured(1L, "1030.00", LocalDateTime.now().minusDays(5));
        order.getPaymentAttempts().add(payment);
        returnRequest = anAcceptedReturn(new BigDecimal("500.00"), false);
        returnsOfTheOrder = new ArrayList<>(List.of(returnRequest));
        when(returnRequestRepository.lockByUuid(returnRequest.getUuid())).thenReturn(Optional.of(returnRequest));
        when(returnRequestRepository.findByOrder_Id(100L)).thenReturn(returnsOfTheOrder);
        when(orderRepository.lockByUuid(order.getUuid())).thenReturn(Optional.of(order));
    }

    @Nested
    class Request {

        @Test
        void accepted_refundsTheLatestPaymentUnderTheReturnKey() {
            when(paymentService.refundWithIdempotencyKey(any(), any(), any(), anyString()))
                    .thenAnswer(invocation -> refundRow(invocation.getArgument(3), invocation.getArgument(2), PaymentAttemptStatus.SUCCESS));

            assertThat(delegate.requestWithinTransaction(returnRequest.getUuid())).isTrue();

            verify(paymentService).refundWithIdempotencyKey(order, payment, new Money(new BigDecimal("500.00"), CurrencyCode.EUR),
                    "return-" + returnRequest.getUuid());
            assertThat(returnRequest.getRefundRequestedAt()).isNotNull();
            assertThat(returnRequest.getRefundAttempts()).isZero();
            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
            verify(returnRequestRepository).save(returnRequest);
        }

        @Test
        void twoCapturedPayments_latestFirstThenTheEarlierUnderItsOwnKey() {
            final PaymentEntity latest = captured(2L, "300.00", LocalDateTime.now().minusDays(1));
            order.getPaymentAttempts().add(latest);
            when(paymentService.refundWithIdempotencyKey(any(), any(), any(), anyString()))
                    .thenAnswer(invocation -> refundRow(invocation.getArgument(3), invocation.getArgument(2), PaymentAttemptStatus.SUCCESS));

            assertThat(delegate.requestWithinTransaction(returnRequest.getUuid())).isTrue();

            verify(paymentService).refundWithIdempotencyKey(order, latest, new Money(new BigDecimal("300.00"), CurrencyCode.EUR),
                    "return-" + returnRequest.getUuid());
            verify(paymentService).refundWithIdempotencyKey(order, payment, new Money(new BigDecimal("200.00"), CurrencyCode.EUR),
                    "return-" + returnRequest.getUuid() + "-1");
        }

        @Test
        void retry_skipsAKeyStripeAlreadyAccepted() {
            final PaymentEntity latest = captured(2L, "300.00", LocalDateTime.now().minusDays(1));
            order.getPaymentAttempts().add(latest);
            order.getPaymentAttempts().add(refundRow("return-" + returnRequest.getUuid(),
                    new Money(new BigDecimal("300.00"), CurrencyCode.EUR), PaymentAttemptStatus.SUCCESS, latest));
            when(paymentService.refundWithIdempotencyKey(any(), any(), any(), anyString()))
                    .thenAnswer(invocation -> refundRow(invocation.getArgument(3), invocation.getArgument(2), PaymentAttemptStatus.SUCCESS));

            assertThat(delegate.requestWithinTransaction(returnRequest.getUuid())).isTrue();

            verify(paymentService).refundWithIdempotencyKey(order, payment, new Money(new BigDecimal("200.00"), CurrencyCode.EUR),
                    "return-" + returnRequest.getUuid() + "-1");
            verify(paymentService, never()).refundWithIdempotencyKey(any(), eq(latest), any(), anyString());
        }

        @ParameterizedTest
        @EnumSource(value = PaymentAttemptStatus.class, names = {"FAILED", "CANCELED"})
        void rejectedByStripe_countsAFailure(final PaymentAttemptStatus status) {
            when(paymentService.refundWithIdempotencyKey(any(), any(), any(), anyString()))
                    .thenAnswer(invocation -> refundRow(invocation.getArgument(3), invocation.getArgument(2), status));

            assertThat(delegate.requestWithinTransaction(returnRequest.getUuid())).isFalse();

            assertThat(returnRequest.getRefundRequestedAt()).isNull();
            assertThat(returnRequest.getRefundAttempts()).isEqualTo(1);
            assertThat(returnRequest.getRefundLastError()).contains(status.name());
            verify(returnRequestRepository).save(returnRequest);
        }

        @Test
        void notEnoughLeftOnThePayments_countsAFailure() {
            order.getPaymentAttempts().add(refundRow("update-refund", new Money(new BigDecimal("800.00"), CurrencyCode.EUR),
                    PaymentAttemptStatus.SUCCESS, payment));
            when(paymentService.refundWithIdempotencyKey(any(), any(), any(), anyString()))
                    .thenAnswer(invocation -> refundRow(invocation.getArgument(3), invocation.getArgument(2), PaymentAttemptStatus.SUCCESS));

            assertThat(delegate.requestWithinTransaction(returnRequest.getUuid())).isFalse();

            assertThat(returnRequest.getRefundAttempts()).isEqualTo(1);
            assertThat(returnRequest.getRefundLastError()).contains("missing 270.00");
            assertThat(returnRequest.getRefundRequestedAt()).isNull();
        }

        @Test
        void partGivenBackToTheStoreCredit_onlyTheCardPartIsRefunded() {
            returnRequest.setStoreCreditRestoredAmount(new BigDecimal("270.00"));
            when(paymentService.refundWithIdempotencyKey(any(), any(), any(), anyString()))
                    .thenAnswer(invocation -> refundRow(invocation.getArgument(3), invocation.getArgument(2), PaymentAttemptStatus.SUCCESS));

            assertThat(delegate.requestWithinTransaction(returnRequest.getUuid())).isTrue();

            verify(paymentService).refundWithIdempotencyKey(order, payment, new Money(new BigDecimal("230.00"), CurrencyCode.EUR),
                    "return-" + returnRequest.getUuid());
            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
        }

        @Test
        void wholeRefundGivenBackToTheStoreCredit_isConfirmedAtOnceWithoutStripe() {
            returnRequest.setStoreCreditRestoredAmount(returnRequest.getRefundAmount());

            assertThat(delegate.requestWithinTransaction(returnRequest.getUuid())).isTrue();

            verifyNoInteractions(paymentService);
            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        }

        @Test
        void zeroRefund_isConfirmedAtOnceWithoutStripe() {
            returnRequest.setRefundAmount(BigDecimal.ZERO);

            assertThat(delegate.requestWithinTransaction(returnRequest.getUuid())).isTrue();

            verifyNoInteractions(paymentService);
            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
            assertThat(returnRequest.getRefundedAt()).isNotNull();
        }

        @Test
        void alreadyRequested_isSkipped() {
            returnRequest.setRefundRequestedAt(LocalDateTime.now());

            assertThat(delegate.requestWithinTransaction(returnRequest.getUuid())).isFalse();
            verifyNoInteractions(paymentService);
        }

        @ParameterizedTest
        @EnumSource(value = ReturnStatus.class, names = "ACCEPTED", mode = EnumSource.Mode.EXCLUDE)
        void notAccepted_isSkipped(final ReturnStatus status) {
            returnRequest.setStatus(status);

            assertThat(delegate.requestWithinTransaction(returnRequest.getUuid())).isFalse();
            verifyNoInteractions(paymentService);
        }

        @Test
        void unknownReturn_isSkipped() {
            final UUID unknown = UUID.randomUUID();
            when(returnRequestRepository.lockByUuid(unknown)).thenReturn(Optional.empty());

            assertThat(delegate.requestWithinTransaction(unknown)).isFalse();
            verifyNoInteractions(paymentService);
        }

        @Test
        void recordFailure_countsTheAttemptAndTruncatesTheError() {
            returnRequest.setRefundAttempts(MAX_ATTEMPTS - 1);

            delegate.recordFailureWithinTransaction(returnRequest.getUuid(), "x".repeat(1500));

            assertThat(returnRequest.getRefundAttempts()).isEqualTo(MAX_ATTEMPTS);
            assertThat(returnRequest.getRefundLastError()).hasSize(1000);
            verify(returnRequestRepository).save(returnRequest);
        }

        @Test
        void lastAttempt_alertsTheAdminsOnce() {
            returnRequest.setRefundAttempts(MAX_ATTEMPTS - 1);

            delegate.recordFailureWithinTransaction(returnRequest.getUuid(), "Stripe unavailable");

            final ArgumentCaptor<AdminAlertEvent> alert = ArgumentCaptor.forClass(AdminAlertEvent.class);
            verify(eventPublisher).publishEvent(alert.capture());
            assertThat(alert.getValue().getAdminAlertDto().getType()).isEqualTo(AdminAlertType.RETURN_REFUND_ABANDONED);
            assertThat(alert.getValue().getAdminAlertDto().getReturnUuid()).isEqualTo(returnRequest.getUuid());
            assertThat(alert.getValue().getAdminAlertDto().getOrderUuid()).isEqualTo(order.getUuid());
            assertThat(alert.getValue().getAdminAlertDto().getAmount()).isEqualByComparingTo("500.00");
            assertThat(alert.getValue().getAdminAlertDto().getAttempts()).isEqualTo(MAX_ATTEMPTS);
            assertThat(alert.getValue().getAdminAlertDto().getError()).isEqualTo("Stripe unavailable");
        }

        @Test
        void attemptsBeforeTheLast_noAlert() {
            returnRequest.setRefundAttempts(MAX_ATTEMPTS - 2);

            delegate.recordFailureWithinTransaction(returnRequest.getUuid(), "Stripe unavailable");

            verify(eventPublisher, never()).publishEvent(any(AdminAlertEvent.class));
        }

        @Test
        void afterARefundFailedAtTheBank_newKeySeries() {
            returnRequest.setRefundGeneration(2);
            when(paymentService.refundWithIdempotencyKey(any(), any(), any(), anyString()))
                    .thenAnswer(invocation -> refundRow(invocation.getArgument(3), invocation.getArgument(2), PaymentAttemptStatus.SUCCESS));

            assertThat(delegate.requestWithinTransaction(returnRequest.getUuid())).isTrue();

            verify(paymentService).refundWithIdempotencyKey(order, payment, new Money(new BigDecimal("500.00"), CurrencyCode.EUR),
                    "return-" + returnRequest.getUuid() + "-r2");
        }
    }

    @Nested
    class AdminFollowUp {

        @BeforeEach
        void abandoned() {
            returnRequest.setRefundAttempts(MAX_ATTEMPTS);
            returnRequest.setRefundLastError("Refund rejected by the payment processor: FAILED");
            when(returnRequestRepository.findOrderUuidByUuid(returnRequest.getUuid())).thenReturn(Optional.of(order.getUuid()));
        }

        @Test
        void retry_resetsTheAttempts() {
            delegate.resetAttemptsWithinTransaction(returnRequest.getUuid());

            assertThat(returnRequest.getRefundAttempts()).isZero();
            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
            verify(returnRequestRepository).save(returnRequest);
        }

        @Test
        void retry_refundAlreadyAcceptedByStripe_conflict() {
            returnRequest.setRefundRequestedAt(LocalDateTime.now());

            assertThatThrownBy(() -> delegate.resetAttemptsWithinTransaction(returnRequest.getUuid()))
                    .isInstanceOf(InvalidReturnStatusTransitionException.class)
                    .hasMessageContaining("accepted by Stripe");
            assertThat(returnRequest.getRefundAttempts()).isEqualTo(MAX_ATTEMPTS);
        }

        @Test
        void retry_storeCreditReturn_conflict() {
            returnRequest.setRefundMethod(RefundMethod.STORE_CREDIT);

            assertThatThrownBy(() -> delegate.resetAttemptsWithinTransaction(returnRequest.getUuid()))
                    .isInstanceOf(InvalidReturnStatusTransitionException.class);
        }

        @Test
        void retry_unknownReturn_notFound() {
            final UUID unknown = UUID.randomUUID();

            assertThatThrownBy(() -> delegate.resetAttemptsWithinTransaction(unknown)).isInstanceOf(ReturnRequestNotFoundException.class);
        }

        @Test
        void manual_partialReturn_isRefundedWithTheNote_orderStaysDelivered() {
            delegate.markRefundedManuallyWithinTransaction(returnRequest.getUuid(), "  Bank transfer VIR-123  ");

            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
            assertThat(returnRequest.getRefundedAt()).isNotNull();
            assertThat(returnRequest.getManualRefundNote()).isEqualTo("Bank transfer VIR-123");
            assertThat(returnRequest.getRefundLastError()).isNull();
            assertThat(order.getReturnedAmount()).isEqualByComparingTo("500.00");
            assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
            verify(orderRepository).lockByUuid(order.getUuid());
            verify(returnRequestRepository).save(returnRequest);
            verify(orderRepository).save(order);
            verify(eventPublisher).publishEvent(any(ReturnRefundedEvent.class));
            verifyNoInteractions(paymentService);
        }

        @Test
        void manual_totalReturn_closesTheOrder() {
            returnRequest.setTotalReturn(true);

            delegate.markRefundedManuallyWithinTransaction(returnRequest.getUuid(), "Stripe dashboard");

            assertThat(order.getStatus()).isEqualTo(OrderStatus.RETURNED);
        }

        @Test
        void manual_notAccepted_conflict() {
            returnRequest.setStatus(ReturnStatus.REFUNDED);

            assertThatThrownBy(() -> delegate.markRefundedManuallyWithinTransaction(returnRequest.getUuid(), "note"))
                    .isInstanceOf(InvalidReturnStatusTransitionException.class);
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void manual_unknownReturn_notFound() {
            final UUID unknown = UUID.randomUUID();

            assertThatThrownBy(() -> delegate.markRefundedManuallyWithinTransaction(unknown, "note"))
                    .isInstanceOf(ReturnRequestNotFoundException.class);
        }
    }

    @Nested
    class Confirm {

        @Test
        void partialReturn_becomesRefunded_orderStaysDelivered() {
            requestedWith(PaymentAttemptStatus.SUCCESS);

            assertThat(delegate.confirmRefundsWithinTransaction(order)).isEqualTo(1);

            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
            assertThat(returnRequest.getRefundedAt()).isNotNull();
            assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
            assertThat(order.getReturnedAmount()).isEqualByComparingTo("500.00");
            final ArgumentCaptor<ReturnRefundedEvent> event = ArgumentCaptor.forClass(ReturnRefundedEvent.class);
            verify(eventPublisher).publishEvent(event.capture());
            assertThat(event.getValue().getReturnEventDto().getRefundAmount()).isEqualByComparingTo("500.00");
            verify(orderRepository).save(order);
        }

        @Test
        void totalReturn_marksTheOrderReturned_andAddsToTheReturnedAmount() {
            returnRequest.setTotalReturn(true);
            order.setReturnedAmount(new BigDecimal("30.00"));
            requestedWith(PaymentAttemptStatus.PROCESSING);

            assertThat(delegate.confirmRefundsWithinTransaction(order)).isEqualTo(1);

            assertThat(order.getStatus()).isEqualTo(OrderStatus.RETURNED);
            assertThat(order.getReturnedAmount()).isEqualByComparingTo("530.00");
        }

        @Test
        void refundNotRequestedYet_isNotConfirmed() {
            order.getPaymentAttempts().add(refundRow("return-" + returnRequest.getUuid(),
                    new Money(new BigDecimal("500.00"), CurrencyCode.EUR), PaymentAttemptStatus.SUCCESS, payment));

            assertThat(delegate.confirmRefundsWithinTransaction(order)).isZero();

            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
            verifyNoInteractions(eventPublisher);
            verify(orderRepository, never()).save(any());
        }

        @Test
        void refundPartlyAccepted_isNotConfirmed() {
            returnRequest.setRefundRequestedAt(LocalDateTime.now());
            order.getPaymentAttempts().add(refundRow("return-" + returnRequest.getUuid(),
                    new Money(new BigDecimal("200.00"), CurrencyCode.EUR), PaymentAttemptStatus.SUCCESS, payment));

            assertThat(delegate.confirmRefundsWithinTransaction(order)).isZero();
            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
        }

        @Test
        void fallback_confirmsOnlySucceededRefunds() {
            requestedWith(PaymentAttemptStatus.PROCESSING);

            assertThat(delegate.confirmSucceededRefundsWithinTransaction(order.getUuid())).isZero();
            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);

            order.getPaymentAttempts().getLast().setStatus(PaymentAttemptStatus.SUCCESS);
            assertThat(delegate.confirmSucceededRefundsWithinTransaction(order.getUuid())).isEqualTo(1);
            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        }

        @Test
        void fallback_orderGone_confirmsNothing() {
            final UUID unknown = UUID.randomUUID();
            when(orderRepository.lockByUuid(unknown)).thenReturn(Optional.empty());

            assertThat(delegate.confirmSucceededRefundsWithinTransaction(unknown)).isZero();
        }

        private void requestedWith(final PaymentAttemptStatus status) {
            returnRequest.setRefundRequestedAt(LocalDateTime.now());
            order.getPaymentAttempts().add(refundRow("return-" + returnRequest.getUuid(),
                    new Money(new BigDecimal("500.00"), CurrencyCode.EUR), status, payment));
        }
    }

    @Nested
    class RefundFailedAtTheBank {

        @Test
        void requestedReturn_isOpenAgainForTheAdmin_customerAndAdminsTold() {
            returnRequest.setRefundRequestedAt(LocalDateTime.now());
            order.getPaymentAttempts().add(refundRow("return-" + returnRequest.getUuid(),
                    new Money(new BigDecimal("500.00"), CurrencyCode.EUR), PaymentAttemptStatus.FAILED));

            assertThat(delegate.reopenFailedRefundWithinTransaction(order, returnRequest.getUuid(), "expired_or_canceled_card")).isTrue();

            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
            assertThat(returnRequest.getRefundRequestedAt()).isNull();
            assertThat(returnRequest.getRefundAttempts()).isEqualTo(MAX_ATTEMPTS);
            assertThat(returnRequest.getRefundGeneration()).isEqualTo(1);
            assertThat(returnRequest.getRefundLastError()).contains("refund.failed").contains("expired_or_canceled_card");
            verify(returnRequestRepository).save(returnRequest);
            verify(orderRepository).save(order);
            final ArgumentCaptor<ApplicationEvent> events = ArgumentCaptor.forClass(ApplicationEvent.class);
            verify(eventPublisher, times(2)).publishEvent(events.capture());
            assertThat(events.getAllValues().get(0)).isInstanceOf(ReturnRefundFailedEvent.class);
            final AdminAlertEvent alert = (AdminAlertEvent) events.getAllValues().get(1);
            assertThat(alert.getAdminAlertDto().getType()).isEqualTo(AdminAlertType.RETURN_REFUND_FAILED);
            assertThat(alert.getAdminAlertDto().getAmount()).isEqualByComparingTo("500.00");
            assertThat(alert.getAdminAlertDto().getError()).isEqualTo("expired_or_canceled_card");
        }

        @Test
        void refundedTotalReturn_isReopened_returnedAmountTakenBack_orderDeliveredAgain() {
            returnRequest = anAcceptedReturn(new BigDecimal("1030.00"), true);
            when(returnRequestRepository.lockByUuid(returnRequest.getUuid())).thenReturn(Optional.of(returnRequest));
            returnRequest.setStatus(ReturnStatus.REFUNDED);
            returnRequest.setRefundRequestedAt(LocalDateTime.now().minusDays(2));
            returnRequest.setRefundedAt(LocalDateTime.now().minusDays(2));
            order.setStatus(OrderStatus.RETURNED);
            order.setReturnedAmount(new BigDecimal("1030.00"));

            assertThat(delegate.reopenFailedRefundWithinTransaction(order, returnRequest.getUuid(), "lost_or_stolen_card")).isTrue();

            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
            assertThat(returnRequest.getRefundedAt()).isNull();
            assertThat(order.getReturnedAmount()).isEqualByComparingTo("0");
            assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        }

        @Test
        void refundedPartialReturn_orderStatusUnchanged() {
            returnRequest.setStatus(ReturnStatus.REFUNDED);
            returnRequest.setRefundedAt(LocalDateTime.now());
            order.setStatus(OrderStatus.RETURNED);
            order.setReturnedAmount(new BigDecimal("800.00"));

            assertThat(delegate.reopenFailedRefundWithinTransaction(order, returnRequest.getUuid(), "unknown")).isTrue();

            assertThat(order.getReturnedAmount()).isEqualByComparingTo("300.00");
            assertThat(order.getStatus()).isEqualTo(OrderStatus.RETURNED);
        }

        @Test
        void settledByHand_notReopened() {
            returnRequest.setStatus(ReturnStatus.REFUNDED);
            returnRequest.setManualRefundNote("Virement");

            assertThat(delegate.reopenFailedRefundWithinTransaction(order, returnRequest.getUuid(), "unknown")).isFalse();

            assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
            verify(returnRequestRepository, never()).save(any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void otherStatus_notReopened() {
            returnRequest.setStatus(ReturnStatus.REFUSED_AFTER_INSPECTION);

            assertThat(delegate.reopenFailedRefundWithinTransaction(order, returnRequest.getUuid(), "unknown")).isFalse();

            verifyNoInteractions(eventPublisher);
        }

        @Test
        void unknownReturn_notReopened() {
            final UUID unknown = UUID.randomUUID();
            when(returnRequestRepository.lockByUuid(unknown)).thenReturn(Optional.empty());

            assertThat(delegate.reopenFailedRefundWithinTransaction(order, unknown, "unknown")).isFalse();

            verifyNoInteractions(eventPublisher);
        }
    }

    private ReturnRequestEntity anAcceptedReturn(final BigDecimal refundAmount, final boolean totalReturn) {
        return ReturnRequestEntity.builder()
                .id(1L)
                .uuid(UUID.randomUUID())
                .order(order)
                .status(ReturnStatus.ACCEPTED)
                .reason(ReturnReason.WITHDRAWAL)
                .acceptedAt(LocalDateTime.now().minusMinutes(10))
                .refundAmount(refundAmount)
                .refundShippingAmount(BigDecimal.ZERO)
                .totalReturn(totalReturn)
                .build();
    }

    private PaymentEntity captured(final Long id, final String amount, final LocalDateTime createdAt) {
        final PaymentEntity captured = PaymentEntityBuilder.aValidPaymentBuilder().id(id)
                .amount(new Money(new BigDecimal(amount), CurrencyCode.EUR)).orderEntity(order).build();
        ReflectionTestUtils.setField(captured, "createdAt", createdAt);
        return captured;
    }

    private PaymentEntity refundRow(final String key, final Money amount, final PaymentAttemptStatus status) {
        return refundRow(key, amount, status, payment);
    }

    private PaymentEntity refundRow(final String key, final Money amount, final PaymentAttemptStatus status, final PaymentEntity original) {
        return PaymentEntityBuilder.aValidPaymentBuilder().transactionType(TransactionType.REFUND).idempotencyKey(key)
                .amount(amount).status(status).originalPayment(original).orderEntity(order).build();
    }
}
