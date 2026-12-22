package com.novatech.cybertech.utils;

import com.novatech.cybertech.dto.request.stripe.StripeWebhookEventDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.entities.enums.TransactionType;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.entities.valueObjects.Money;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.PaymentEntityBuilder;
import com.novatech.cybertech.fixtures.dto.PaymentDtoFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OrderPaymentUtilsTest {

    private static PaymentEntity attempt(final TransactionType type, final PaymentAttemptStatus status, final String amount) {
        return PaymentEntityBuilder.aValidPaymentBuilder()
                .transactionType(type)
                .status(status)
                .amount(new Money(new BigDecimal(amount), CurrencyCode.EUR))
                .build();
    }

    private static OrderEntity orderWith(final PaymentEntity... attempts) {
        return OrderEntityBuilder.aValidOrderBuilder().paymentAttempts(new ArrayList<>(List.of(attempts))).build();
    }

    @Test
    @DisplayName("netPaid = captured payments - accepted refunds (SUCCESS and pending PROCESSING); failed rows ignored")
    void netPaid_countsCapturedPaymentsAndAcceptedRefunds() {
        final OrderEntity order = orderWith(
                attempt(TransactionType.PAYMENT, PaymentAttemptStatus.SUCCESS, "100.00"),
                attempt(TransactionType.PAYMENT, PaymentAttemptStatus.FAILED, "50.00"),
                attempt(TransactionType.REFUND, PaymentAttemptStatus.SUCCESS, "20.00"),
                attempt(TransactionType.REFUND, PaymentAttemptStatus.PROCESSING, "10.00"),
                attempt(TransactionType.REFUND, PaymentAttemptStatus.FAILED, "5.00"));

        assertThat(OrderPaymentUtils.netPaidAmount(order)).isEqualByComparingTo("70.00");
        assertThat(OrderPaymentUtils.refundedAmount(order)).isEqualByComparingTo("30.00");
    }

    @Test
    @DisplayName("null payment collection (fresh @SuperBuilder order) -> zero, no NPE")
    void nullCollection_isZero() {
        final OrderEntity order = OrderEntityBuilder.aValidOrderBuilder().paymentAttempts(null).build();

        assertThat(OrderPaymentUtils.netPaidAmount(order)).isEqualByComparingTo("0");
        assertThat(OrderPaymentUtils.refundedAmount(order)).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("remainingRefundable only subtracts accepted refunds linked to THAT payment")
    void remainingRefundable_perPayment() {
        final PaymentEntity payment = PaymentEntityBuilder.aValidPaymentBuilder().id(1L)
                .transactionType(TransactionType.PAYMENT).status(PaymentAttemptStatus.SUCCESS)
                .amount(new Money(new BigDecimal("100.00"), CurrencyCode.EUR)).build();
        final PaymentEntity other = PaymentEntityBuilder.aValidPaymentBuilder().id(2L)
                .transactionType(TransactionType.PAYMENT).status(PaymentAttemptStatus.SUCCESS)
                .amount(new Money(new BigDecimal("50.00"), CurrencyCode.EUR)).build();
        final PaymentEntity linkedRefund = attempt(TransactionType.REFUND, PaymentAttemptStatus.PROCESSING, "30.00");
        linkedRefund.setOriginalPayment(payment);
        final PaymentEntity otherRefund = attempt(TransactionType.REFUND, PaymentAttemptStatus.SUCCESS, "50.00");
        otherRefund.setOriginalPayment(other);
        final PaymentEntity failedRefund = attempt(TransactionType.REFUND, PaymentAttemptStatus.FAILED, "70.00");
        failedRefund.setOriginalPayment(payment);
        final OrderEntity order = orderWith(payment, other, linkedRefund, otherRefund, failedRefund);

        assertThat(OrderPaymentUtils.remainingRefundable(order, payment)).isEqualByComparingTo("70.00");
        assertThat(OrderPaymentUtils.remainingRefundable(order, other)).isEqualByComparingTo("0");
    }

    @ParameterizedTest
    @EnumSource(value = PaymentAttemptStatus.class, names = {"FAILED", "CANCELED"})
    @DisplayName("FAILED and CANCELED are rejections")
    void rejectedStatuses(final PaymentAttemptStatus status) {
        assertThat(OrderPaymentUtils.isRejected(attempt(TransactionType.REFUND, status, "1.00"))).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = PaymentAttemptStatus.class, names = {"SUCCESS", "PROCESSING", "CREATED"})
    @DisplayName("SUCCESS, PROCESSING (Stripe pending) and CREATED are not rejections")
    void nonRejectedStatuses(final PaymentAttemptStatus status) {
        assertThat(OrderPaymentUtils.isRejected(attempt(TransactionType.PAYMENT, status, "1.00"))).isFalse();
    }
    @Test
    @DisplayName("latestPaymentAttempt = most recent PAYMENT row; refunds ignored; empty without payments")
    void latestPaymentAttempt_isTheMostRecentPayment() {
        final PaymentEntity older = PaymentEntityBuilder.aValidPaymentBuilder().stripePaymentID("pi_old")
                .createdAt(LocalDateTime.now().minusMinutes(2)).build();
        final PaymentEntity latest = PaymentEntityBuilder.aValidPaymentBuilder().stripePaymentID("pi_new")
                .createdAt(LocalDateTime.now().minusMinutes(1)).build();
        final PaymentEntity laterRefund = PaymentEntityBuilder.aValidPaymentBuilder().transactionType(TransactionType.REFUND)
                .createdAt(LocalDateTime.now()).build();

        assertThat(OrderPaymentUtils.latestPaymentAttempt(orderWith(latest, laterRefund, older))).containsSame(latest);
        assertThat(OrderPaymentUtils.latestPaymentAttempt(orderWith(laterRefund))).isEmpty();
        assertThat(OrderPaymentUtils.latestPaymentAttempt(OrderEntityBuilder.aValidOrderBuilder().paymentAttempts(null).build())).isEmpty();
    }

    @Test
    @DisplayName("extractPaymentIntentId reads data.object.id and tolerates a null DTO or payload")
    void extractPaymentIntentId_isNullSafe() {
        final StripeWebhookEventDto event = PaymentDtoFixtures.aValidPaymentSucceededEvent();
        event.getData().getPaymentIntentPayload().setId("pi_123");

        assertThat(OrderPaymentUtils.extractPaymentIntentId(event)).isEqualTo("pi_123");
        assertThat(OrderPaymentUtils.extractPaymentIntentId(null)).isNull();
        event.getData().setPaymentIntentPayload(null);
        assertThat(OrderPaymentUtils.extractPaymentIntentId(event)).isNull();
    }

    @Test
    @DisplayName("store credit: card amount due = total - credit; net paid includes the credit")
    void storeCreditAmounts() {
        final OrderEntity order = OrderEntity.builder()
                .totalAmount(new Money(new BigDecimal("100.00"),
                        CurrencyCode.EUR))
                .paymentAttempts(new ArrayList<>())
                .build();
        assertThat(OrderPaymentUtils.storeCreditOf(order)).isEqualByComparingTo("0");
        assertThat(OrderPaymentUtils.cardAmountDue(order)).isEqualByComparingTo("100.00");

        order.setStoreCreditAmount(new BigDecimal("30.00"));
        assertThat(OrderPaymentUtils.cardAmountDue(order)).isEqualByComparingTo("70.00");
        assertThat(OrderPaymentUtils.netPaidIncludingStoreCredit(order)).isEqualByComparingTo("30.00");
    }
}
