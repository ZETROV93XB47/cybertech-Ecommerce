package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.exceptions.PaymentProcessingException;
import com.novatech.cybertech.services.core.ReturnRefundTransactionalDelegate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReturnRefundServiceImpTest {

    private static final UUID RETURN_UUID = UUID.randomUUID();
    private static final UUID ORDER_UUID = UUID.randomUUID();

    @Mock private ReturnRefundTransactionalDelegate refundDelegate;

    @InjectMocks
    private ReturnRefundServiceImp service;

    @Test
    void requestRefund_returnsWhatTheDelegateDid() {
        when(refundDelegate.requestWithinTransaction(RETURN_UUID)).thenReturn(true);

        assertThat(service.requestRefund(RETURN_UUID)).isTrue();
        verify(refundDelegate, never()).recordFailureWithinTransaction(eq(RETURN_UUID), anyString());
    }

    @Test
    void requestRefund_stripeError_isRecordedAndNeverThrown() {
        when(refundDelegate.requestWithinTransaction(RETURN_UUID)).thenThrow(new PaymentProcessingException("stripe down"));

        assertThat(service.requestRefund(RETURN_UUID)).isFalse();
        verify(refundDelegate).recordFailureWithinTransaction(eq(RETURN_UUID), contains("stripe down"));
    }

    @Test
    void requestRefund_failureRecordingFails_stillNeverThrows() {
        when(refundDelegate.requestWithinTransaction(RETURN_UUID)).thenThrow(new IllegalStateException("db down"));
        doThrow(new IllegalStateException("db still down")).when(refundDelegate).recordFailureWithinTransaction(eq(RETURN_UUID), anyString());

        assertThat(service.requestRefund(RETURN_UUID)).isFalse();
    }

    @Test
    void confirmSucceededRefunds_returnsTheCount() {
        when(refundDelegate.confirmSucceededRefundsWithinTransaction(ORDER_UUID)).thenReturn(2);

        assertThat(service.confirmSucceededRefunds(ORDER_UUID)).isEqualTo(2);
    }

    @Test
    void confirmSucceededRefunds_errorGivesZero() {
        when(refundDelegate.confirmSucceededRefundsWithinTransaction(ORDER_UUID)).thenThrow(new IllegalStateException("lock timeout"));

        assertThat(service.confirmSucceededRefunds(ORDER_UUID)).isZero();
    }
}
