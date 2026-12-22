package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.enums.AdminAlertType;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.entities.enums.TransactionType;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.entities.valueObjects.Money;
import com.novatech.cybertech.events.AdminAlertEvent;
import com.novatech.cybertech.exceptions.OrderNotFoundException;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.PaymentEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.PaymentAttemptRepository;
import com.novatech.cybertech.services.core.ReturnRefundTransactionalDelegate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefundFailureServiceImpTest {

    private static final String REFUND_ID = "re_123";
    private static final String EVENT_ID = "evt_123";
    private static final String REASON = "expired_or_canceled_card";

    @Mock private PaymentAttemptRepository attemptRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private ReturnRefundTransactionalDelegate returnRefundDelegate;
    @Mock private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private RefundFailureServiceImp service;

    private OrderEntity order;

    @BeforeEach
    void setUp() {
        order = OrderEntityBuilder.aValidOrderBuilder().id(100L)
                .userEntity(UserEntityBuilder.aValidUserBuilder().email("jane@example.com").build()).build();
    }

    @Test
    void refundOfAReturn_rowFailed_returnReopened_noOrderAlert() {
        final UUID returnUuid = UUID.randomUUID();
        final PaymentEntity refund = refundRow("return-" + returnUuid, PaymentAttemptStatus.SUCCESS);
        when(attemptRepository.findByStripePaymentID(REFUND_ID)).thenReturn(Optional.of(refund));
        when(orderRepository.lockByUuid(order.getUuid())).thenReturn(Optional.of(order));
        when(returnRefundDelegate.reopenFailedRefundWithinTransaction(order, returnUuid, REASON)).thenReturn(true);

        assertThat(service.handleRefundFailed(REFUND_ID, REASON, EVENT_ID)).isTrue();

        assertThat(refund.getStatus()).isEqualTo(PaymentAttemptStatus.FAILED);
        assertThat(refund.getProviderEventId()).isEqualTo(EVENT_ID);
        verify(attemptRepository).save(refund);
        verify(returnRefundDelegate).reopenFailedRefundWithinTransaction(order, returnUuid, REASON);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void refundOfAnOrder_rowFailed_adminAlerted() {
        final PaymentEntity refund = refundRow("cancel-" + UUID.randomUUID(), PaymentAttemptStatus.PROCESSING);
        when(attemptRepository.findByStripePaymentID(REFUND_ID)).thenReturn(Optional.of(refund));
        when(orderRepository.lockByUuid(order.getUuid())).thenReturn(Optional.of(order));

        assertThat(service.handleRefundFailed(REFUND_ID, null, EVENT_ID)).isTrue();

        assertThat(refund.getStatus()).isEqualTo(PaymentAttemptStatus.FAILED);
        verifyNoInteractions(returnRefundDelegate);
        final ArgumentCaptor<AdminAlertEvent> alert = ArgumentCaptor.forClass(AdminAlertEvent.class);
        verify(eventPublisher).publishEvent(alert.capture());
        assertThat(alert.getValue().getAdminAlertDto().getType()).isEqualTo(AdminAlertType.ORDER_REFUND_FAILED);
        assertThat(alert.getValue().getAdminAlertDto().getOrderUuid()).isEqualTo(order.getUuid());
        assertThat(alert.getValue().getAdminAlertDto().getReturnUuid()).isNull();
        assertThat(alert.getValue().getAdminAlertDto().getAmount()).isEqualByComparingTo("120.00");
        assertThat(alert.getValue().getAdminAlertDto().getError()).isEqualTo("unknown");
        assertThat(alert.getValue().getAdminAlertDto().getCustomerEmail()).isEqualTo("jane@example.com");
    }

    @Test
    void returnNotReopened_adminStillAlerted_withTheReturn() {
        final UUID returnUuid = UUID.randomUUID();
        when(attemptRepository.findByStripePaymentID(REFUND_ID)).thenReturn(Optional.of(refundRow("return-" + returnUuid, PaymentAttemptStatus.SUCCESS)));
        when(orderRepository.lockByUuid(order.getUuid())).thenReturn(Optional.of(order));
        when(returnRefundDelegate.reopenFailedRefundWithinTransaction(order, returnUuid, REASON)).thenReturn(false);

        assertThat(service.handleRefundFailed(REFUND_ID, REASON, EVENT_ID)).isTrue();

        final ArgumentCaptor<AdminAlertEvent> alert = ArgumentCaptor.forClass(AdminAlertEvent.class);
        verify(eventPublisher).publishEvent(alert.capture());
        assertThat(alert.getValue().getAdminAlertDto().getReturnUuid()).isEqualTo(returnUuid);
    }

    @Test
    void unknownRefund_notOurs() {
        when(attemptRepository.findByStripePaymentID(REFUND_ID)).thenReturn(Optional.empty());

        assertThat(service.handleRefundFailed(REFUND_ID, REASON, EVENT_ID)).isFalse();

        verifyNoInteractions(orderRepository, returnRefundDelegate, eventPublisher);
    }

    @Test
    void noRefundId_notOurs() {
        assertThat(service.handleRefundFailed(null, REASON, EVENT_ID)).isFalse();

        verifyNoInteractions(attemptRepository);
    }

    @Test
    void notARefundRow_ignored() {
        final PaymentEntity payment = refundRow("pay-1", PaymentAttemptStatus.SUCCESS);
        payment.setTransactionType(TransactionType.PAYMENT);
        when(attemptRepository.findByStripePaymentID(REFUND_ID)).thenReturn(Optional.of(payment));

        assertThat(service.handleRefundFailed(REFUND_ID, REASON, EVENT_ID)).isTrue();

        assertThat(payment.getStatus()).isEqualTo(PaymentAttemptStatus.SUCCESS);
        verifyNoInteractions(orderRepository, eventPublisher);
    }

    @ParameterizedTest
    @EnumSource(value = PaymentAttemptStatus.class, names = {"FAILED", "CANCELED"})
    void alreadyRejected_duplicateIgnored(final PaymentAttemptStatus status) {
        when(attemptRepository.findByStripePaymentID(REFUND_ID)).thenReturn(Optional.of(refundRow("return-" + UUID.randomUUID(), status)));

        assertThat(service.handleRefundFailed(REFUND_ID, REASON, EVENT_ID)).isTrue();

        verify(attemptRepository, never()).save(any());
        verifyNoInteractions(orderRepository, returnRefundDelegate, eventPublisher);
    }

    @Test
    void orderGone_throws_soStripeRetries() {
        when(attemptRepository.findByStripePaymentID(REFUND_ID)).thenReturn(Optional.of(refundRow("return-" + UUID.randomUUID(), PaymentAttemptStatus.SUCCESS)));
        when(orderRepository.lockByUuid(order.getUuid())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.handleRefundFailed(REFUND_ID, REASON, EVENT_ID)).isInstanceOf(OrderNotFoundException.class);
    }

    private PaymentEntity refundRow(final String key, final PaymentAttemptStatus status) {
        return PaymentEntityBuilder.aValidPaymentBuilder().transactionType(TransactionType.REFUND).idempotencyKey(key)
                .stripePaymentID(REFUND_ID).amount(new Money(new BigDecimal("120.00"), CurrencyCode.EUR)).status(status).orderEntity(order).build();
    }
}
