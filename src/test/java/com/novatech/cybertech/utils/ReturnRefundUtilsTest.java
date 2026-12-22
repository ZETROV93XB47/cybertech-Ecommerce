package com.novatech.cybertech.utils;

import com.novatech.cybertech.entities.enums.RefundMethod;
import com.novatech.cybertech.dto.data.ReturnEventDto;
import com.novatech.cybertech.dto.data.ReturnNotificationPayload;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.entities.enums.TransactionType;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.entities.valueObjects.Money;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.PaymentEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link ReturnRefundUtils} (refund keys and amounts) and {@link ReturnEventUtils} (event and payload). */
class ReturnRefundUtilsTest {

    private static final UUID RETURN_UUID = UUID.fromString("0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a60");

    @Test
    void idempotencyKey_latestPaymentHasTheBaseKey_anEarlierOneItsId() {
        final PaymentEntity payment = PaymentEntityBuilder.aValidPaymentBuilder().id(7L).build();

        assertThat(ReturnRefundUtils.idempotencyKey(RETURN_UUID)).isEqualTo("return-" + RETURN_UUID);
        assertThat(ReturnRefundUtils.idempotencyKey(RETURN_UUID, payment, true)).isEqualTo("return-" + RETURN_UUID);
        assertThat(ReturnRefundUtils.idempotencyKey(RETURN_UUID, payment, false)).isEqualTo("return-" + RETURN_UUID + "-7");
    }

    @Test
    void idempotencyKey_aNewSeriesAfterARefundFailedAtTheBank_stillARefundOfTheReturn() {
        final PaymentEntity payment = PaymentEntityBuilder.aValidPaymentBuilder().id(7L).build();

        assertThat(ReturnRefundUtils.idempotencyKey(RETURN_UUID, payment, true, 0)).isEqualTo("return-" + RETURN_UUID);
        assertThat(ReturnRefundUtils.idempotencyKey(RETURN_UUID, payment, true, 1)).isEqualTo("return-" + RETURN_UUID + "-r1");
        assertThat(ReturnRefundUtils.idempotencyKey(RETURN_UUID, payment, false, 2)).isEqualTo("return-" + RETURN_UUID + "-7-r2");
        assertThat(ReturnRefundUtils.idempotencyKey(RETURN_UUID, payment, false, 2)).hasSizeLessThanOrEqualTo(80);
        assertThat(ReturnRefundUtils.isRefundOf(withKey("return-" + RETURN_UUID + "-r1"), RETURN_UUID)).isTrue();
    }

    @Test
    void returnUuidOf_readsTheReturnFromTheKey_emptyForAnOrderRefund() {
        assertThat(ReturnRefundUtils.returnUuidOf(withKey("return-" + RETURN_UUID))).contains(RETURN_UUID);
        assertThat(ReturnRefundUtils.returnUuidOf(withKey("return-" + RETURN_UUID + "-7-r2"))).contains(RETURN_UUID);
        assertThat(ReturnRefundUtils.returnUuidOf(withKey("cancel-" + UUID.randomUUID()))).isEmpty();
        assertThat(ReturnRefundUtils.returnUuidOf(withKey("return-short"))).isEmpty();
        assertThat(ReturnRefundUtils.returnUuidOf(withKey("return-" + "z".repeat(36)))).isEmpty();
        assertThat(ReturnRefundUtils.returnUuidOf(withKey(null))).isEmpty();
    }

    @Test
    void isRefundOf_matchesOnlyTheKeysOfThisReturn() {
        assertThat(ReturnRefundUtils.isRefundOf(withKey("return-" + RETURN_UUID), RETURN_UUID)).isTrue();
        assertThat(ReturnRefundUtils.isRefundOf(withKey("return-" + RETURN_UUID + "-7"), RETURN_UUID)).isTrue();
        assertThat(ReturnRefundUtils.isRefundOf(withKey("return-" + UUID.randomUUID()), RETURN_UUID)).isFalse();
        assertThat(ReturnRefundUtils.isRefundOf(withKey(null), RETURN_UUID)).isFalse();
    }

    @Test
    void outstandingRefund_isTheRefundMinusWhatStripeAccepted_neverNegative() {
        final OrderEntity order = OrderEntityBuilder.aValidOrder();
        order.getPaymentAttempts().add(refund("return-" + RETURN_UUID, "30.00", PaymentAttemptStatus.SUCCESS));
        order.getPaymentAttempts().add(refund("return-" + RETURN_UUID + "-7", "10.00", PaymentAttemptStatus.PROCESSING));
        order.getPaymentAttempts().add(refund("return-" + RETURN_UUID + "-8", "99.00", PaymentAttemptStatus.FAILED));
        order.getPaymentAttempts().add(refund("update-refund", "99.00", PaymentAttemptStatus.SUCCESS));
        final ReturnRequestEntity returnRequest = ReturnRequestEntity.builder().uuid(RETURN_UUID).refundAmount(new BigDecimal("50.00")).build();

        assertThat(ReturnRefundUtils.effectiveRefundedAmount(order, RETURN_UUID)).isEqualByComparingTo("40.00");
        assertThat(ReturnRefundUtils.outstandingRefund(order, returnRequest)).isEqualByComparingTo("10.00");
        returnRequest.setRefundAmount(new BigDecimal("20.00"));
        assertThat(ReturnRefundUtils.outstandingRefund(order, returnRequest)).isEqualByComparingTo("0");
        returnRequest.setRefundAmount(null);
        assertThat(ReturnRefundUtils.outstandingRefund(order, returnRequest)).isEqualByComparingTo("0");
    }

    @Test
    void cardPart_isTheRefundMinusThePartGivenBackToTheOrdersStoreCredit() {
        final OrderEntity order = OrderEntityBuilder.aValidOrder();
        order.getPaymentAttempts().add(refund("return-" + RETURN_UUID, "100.00", PaymentAttemptStatus.SUCCESS));
        final ReturnRequestEntity returnRequest = ReturnRequestEntity.builder().uuid(RETURN_UUID).refundAmount(new BigDecimal("500.00"))
                .storeCreditRestoredAmount(new BigDecimal("270.00")).build();

        assertThat(ReturnRefundUtils.storeCreditRestoredOf(returnRequest)).isEqualByComparingTo("270.00");
        assertThat(ReturnRefundUtils.cardPartOf(returnRequest)).isEqualByComparingTo("230.00");
        // Only the card part is owed by Stripe.
        assertThat(ReturnRefundUtils.outstandingRefund(order, returnRequest)).isEqualByComparingTo("130.00");
        returnRequest.setStoreCreditRestoredAmount(null);
        assertThat(ReturnRefundUtils.storeCreditRestoredOf(returnRequest)).isEqualByComparingTo("0");
        assertThat(ReturnRefundUtils.cardPartOf(returnRequest)).isEqualByComparingTo("500.00");
        returnRequest.setRefundAmount(null);
        assertThat(ReturnRefundUtils.cardPartOf(returnRequest)).isEqualByComparingTo("0");
    }

    @Test
    void markRefundedClosingTotal_returnsTheOrderOnlyOnATotalReturn() {
        final OrderEntity order = OrderEntityBuilder.aValidOrder();
        order.setStatus(com.novatech.cybertech.entities.enums.OrderStatus.DELIVERED);
        final ReturnRequestEntity partial = ReturnRequestEntity.builder().uuid(RETURN_UUID).refundAmount(new BigDecimal("20.00")).build();
        final java.time.LocalDateTime now = java.time.LocalDateTime.now();

        ReturnRefundUtils.markRefundedClosingTotal(order, partial, now);

        assertThat(partial.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        assertThat(partial.getRefundedAt()).isEqualTo(now);
        assertThat(order.getStatus()).isEqualTo(com.novatech.cybertech.entities.enums.OrderStatus.DELIVERED);
        final ReturnRequestEntity total = ReturnRequestEntity.builder().uuid(UUID.randomUUID()).refundAmount(new BigDecimal("30.00"))
                .totalReturn(true).build();
        ReturnRefundUtils.markRefundedClosingTotal(order, total, now);
        assertThat(order.getStatus()).isEqualTo(com.novatech.cybertech.entities.enums.OrderStatus.RETURNED);
        assertThat(order.getReturnedAmount()).isEqualByComparingTo("50.00");
    }

    @Test
    void event_carriesThePartGivenBackToTheStoreCredit_onlyWhenPositive() {
        final ReturnRequestEntity returnRequest = ReturnRequestEntity.builder().uuid(RETURN_UUID).refundAmount(new BigDecimal("500.00"))
                .storeCreditRestoredAmount(new BigDecimal("270.00")).build();

        assertThat(ReturnEventUtils.toPayload(ReturnEventUtils.toEventDto(returnRequest)).getStoreCreditRestoredAmount())
                .isEqualByComparingTo("270.00");
        returnRequest.setStoreCreditRestoredAmount(BigDecimal.ZERO);
        assertThat(ReturnEventUtils.toEventDto(returnRequest).getStoreCreditRestoredAmount()).isNull();
    }

    @Test
    void event_carriesTheReturnTheOrderAndTheCustomer_thenThePayload() {
        final OrderEntity order = OrderEntityBuilder.aValidOrder();
        final ReturnRequestEntity returnRequest = ReturnRequestEntity.builder().uuid(RETURN_UUID).order(order)
                .user(UserEntityBuilder.aValidUserBuilder().firstName("Jane").build())
                .status(ReturnStatus.APPROVED).returnTrackingNumber("RET-DHL-0123456789AB").carrier(ShippingProvider.DHL)
                .refusalReason("scratched").refundAmount(new BigDecimal("45.00")).build();

        final ReturnEventDto event = ReturnEventUtils.toEventDto(returnRequest);
        final ReturnNotificationPayload payload = ReturnEventUtils.toPayload(event);

        assertThat(event.getOrderUuid()).isEqualTo(order.getUuid());
        assertThat(event.getUserContactDto().getName()).isEqualTo("Jane");
        assertThat(payload.getReturnUuid()).isEqualTo(RETURN_UUID);
        assertThat(payload.getUserName()).isEqualTo("Jane");
        assertThat(payload.getCarrier()).isEqualTo("DHL");
        assertThat(payload.getTrackingNumber()).isEqualTo("RET-DHL-0123456789AB");
        assertThat(payload.getRefusalReason()).isEqualTo("scratched");
        assertThat(payload.getRefundAmount()).isEqualByComparingTo("45.00");
    }

    @Test
    void event_withoutOrderNorCustomer_hasNulls() {
        final ReturnEventDto event = ReturnEventUtils.toEventDto(ReturnRequestEntity.builder().uuid(RETURN_UUID).build());
        final ReturnNotificationPayload payload = ReturnEventUtils.toPayload(event);

        assertThat(event.getOrderUuid()).isNull();
        assertThat(event.getUserContactDto()).isNull();
        assertThat(payload.getUserName()).isNull();
        assertThat(payload.getCarrier()).isNull();
    }

    private static PaymentEntity withKey(final String key) {
        return PaymentEntityBuilder.aValidPaymentBuilder().idempotencyKey(key).build();
    }

    private static PaymentEntity refund(final String key, final String amount, final PaymentAttemptStatus status) {
        return PaymentEntityBuilder.aValidPaymentBuilder().transactionType(TransactionType.REFUND).idempotencyKey(key)
                .amount(new Money(new BigDecimal(amount), CurrencyCode.EUR)).status(status).build();
    }

    @Test
    void refundMethod_nullBeforeStoreCreditExisted_isCard() {
        final ReturnRequestEntity old = ReturnRequestEntity.builder().refundMethod(null).build();
        final ReturnRequestEntity storeCredit = ReturnRequestEntity.builder().refundMethod(RefundMethod.STORE_CREDIT).build();

        assertThat(ReturnRefundUtils.refundMethodOf(old)).isEqualTo(RefundMethod.CARD);
        assertThat(ReturnRefundUtils.isStoreCredit(old)).isFalse();
        assertThat(ReturnRefundUtils.isStoreCredit(storeCredit)).isTrue();
        assertThat(ReturnRefundUtils.isStoreCredit(ReturnRequestEntity.builder().build())).isFalse();
    }

    @Test
    void markRefunded_setsTheStatusAndAddsTheRefundToTheOrder() {
        final OrderEntity order = OrderEntity.builder().returnedAmount(new BigDecimal("100.00")).build();
        final ReturnRequestEntity returnRequest = ReturnRequestEntity.builder().status(ReturnStatus.ACCEPTED)
                .refundAmount(new BigDecimal("19.90")).build();
        final java.time.LocalDateTime now = java.time.LocalDateTime.now();

        ReturnRefundUtils.markRefunded(order, returnRequest, now);
        ReturnRefundUtils.markRefunded(OrderEntity.builder().build(), ReturnRequestEntity.builder().build(), now);

        assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        assertThat(returnRequest.getRefundedAt()).isEqualTo(now);
        assertThat(order.getReturnedAmount()).isEqualByComparingTo("119.90");
    }
}
