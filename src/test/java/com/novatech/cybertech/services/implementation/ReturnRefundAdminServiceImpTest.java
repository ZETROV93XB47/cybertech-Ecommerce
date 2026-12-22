package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.response.returns.ReturnRefundFailureResponseDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.enums.RefundMethod;
import com.novatech.cybertech.entities.enums.ReturnReason;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException;
import com.novatech.cybertech.exceptions.ReturnRequestNotFoundException;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.mappers.entity.ReturnRequestMapper;
import com.novatech.cybertech.mappers.entity.ReturnRequestMapperImpl;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.services.core.ReturnRefundService;
import com.novatech.cybertech.services.core.ReturnRequestService;
import com.novatech.cybertech.services.core.ReturnRefundTransactionalDelegate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReturnRefundAdminServiceImpTest {

    private static final int MAX_ATTEMPTS = 5;

    @Mock private ReturnRequestRepository returnRequestRepository;
    @Mock private ReturnRequestService returnRequestService;
    private final ReturnRequestMapper returnRequestMapper = new ReturnRequestMapperImpl();
    @Mock private ReturnRefundTransactionalDelegate refundDelegate;
    @Mock private ReturnRefundService returnRefundService;

    @InjectMocks
    private ReturnRefundAdminServiceImp service;

    private OrderEntity order;
    private ReturnRequestEntity returnRequest;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "maxAttempts", MAX_ATTEMPTS);
        order = OrderEntityBuilder.aValidOrder();
        returnRequest = ReturnRequestEntity.builder().id(1L).uuid(UUID.randomUUID()).order(order)
                .user(UserEntityBuilder.aValidUserBuilder().email("jane@example.com").build())
                .status(ReturnStatus.ACCEPTED).reason(ReturnReason.WITHDRAWAL).acceptedAt(LocalDateTime.now().minusDays(1))
                .refundAmount(new BigDecimal("500.00")).storeCreditRestoredAmount(new BigDecimal("100.00"))
                .refundAttempts(MAX_ATTEMPTS).refundLastError("Stripe unavailable").build();
    }

    @Test
    void refundFailures_carryTheCardPartTheAttemptsAndTheAbandonFlag() {
        final ReturnRequestEntity stillRetried = ReturnRequestEntity.builder().id(2L).uuid(UUID.randomUUID())
                .status(ReturnStatus.ACCEPTED).refundAmount(new BigDecimal("20.00")).refundAttempts(2).build();
        final Pageable pageable = PageRequest.of(0, 20);
        when(returnRequestRepository.findRefundFailures(pageable)).thenReturn(new PageImpl<>(List.of(returnRequest, stillRetried)));

        final List<ReturnRefundFailureResponseDto> failures = service.findRefundFailures(pageable).getContent();

        assertThat(failures.get(0)).satisfies(failure -> {
            assertThat(failure.getReturnUuid()).isEqualTo(returnRequest.getUuid());
            assertThat(failure.getOrderUuid()).isEqualTo(order.getUuid());
            assertThat(failure.getCustomerEmail()).isEqualTo("jane@example.com");
            assertThat(failure.getRefundMethod()).isEqualTo(RefundMethod.CARD);
            assertThat(failure.getRefundAmount()).isEqualByComparingTo("500.00");
            assertThat(failure.getOutstandingCardRefund()).isEqualByComparingTo("400.00");
            assertThat(failure.getRefundAttempts()).isEqualTo(MAX_ATTEMPTS);
            assertThat(failure.getMaxAttempts()).isEqualTo(MAX_ATTEMPTS);
            assertThat(failure.isAbandoned()).isTrue();
            assertThat(failure.getRefundLastError()).isEqualTo("Stripe unavailable");
        });
        assertThat(failures.get(1)).satisfies(failure -> {
            assertThat(failure.getOrderUuid()).isNull();
            assertThat(failure.getCustomerEmail()).isNull();
            assertThat(failure.getOutstandingCardRefund()).isEqualByComparingTo("20.00");
            assertThat(failure.isAbandoned()).isFalse();
        });
    }

    @Test
    void retryRefund_resetsThenRequestsThenReadsTheReturnBack() {
        when(returnRefundService.requestRefund(returnRequest.getUuid())).thenReturn(true);
        when(returnRequestService.getForAdmin(returnRequest.getUuid())).thenReturn(returnRequestMapper.toResponseDto(returnRequest));

        final ReturnRequestResponseDto response = service.retryRefund(returnRequest.getUuid());

        assertThat(response.getUuid()).isEqualTo(returnRequest.getUuid());
        final InOrder order = inOrder(refundDelegate, returnRefundService);
        order.verify(refundDelegate).resetAttemptsWithinTransaction(returnRequest.getUuid());
        order.verify(returnRefundService).requestRefund(returnRequest.getUuid());
    }

    @Test
    void retryRefund_nothingToRetry_conflictWithoutRequest() {
        doThrow(new InvalidReturnStatusTransitionException("refunded")).when(refundDelegate).resetAttemptsWithinTransaction(returnRequest.getUuid());

        assertThatThrownBy(() -> service.retryRefund(returnRequest.getUuid())).isInstanceOf(InvalidReturnStatusTransitionException.class);
        verifyNoInteractions(returnRefundService);
    }

    @Test
    void markRefundedManually_settlesThenReadsTheReturnBack() {
        returnRequest.setStatus(ReturnStatus.REFUNDED);
        returnRequest.setManualRefundNote("Bank transfer");
        when(returnRequestService.getForAdmin(returnRequest.getUuid())).thenReturn(returnRequestMapper.toResponseDto(returnRequest));

        final ReturnRequestResponseDto response = service.markRefundedManually(returnRequest.getUuid(), "Bank transfer");

        assertThat(response.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        assertThat(response.isRefundedManually()).isTrue();
        org.mockito.Mockito.verify(refundDelegate).markRefundedManuallyWithinTransaction(returnRequest.getUuid(), "Bank transfer");
    }

    @Test
    void readBack_returnGone_notFound() {
        when(returnRequestService.getForAdmin(returnRequest.getUuid())).thenThrow(new ReturnRequestNotFoundException("gone"));

        assertThatThrownBy(() -> service.markRefundedManually(returnRequest.getUuid(), "note")).isInstanceOf(ReturnRequestNotFoundException.class);
    }
}
