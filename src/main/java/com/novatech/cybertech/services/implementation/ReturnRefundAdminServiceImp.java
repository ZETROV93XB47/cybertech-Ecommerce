package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.response.returns.ReturnRefundFailureResponseDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.services.core.ReturnRefundAdminService;
import com.novatech.cybertech.services.core.ReturnRefundService;
import com.novatech.cybertech.services.core.ReturnRequestService;
import com.novatech.cybertech.services.core.ReturnRefundTransactionalDelegate;
import com.novatech.cybertech.utils.ReturnRefundUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * See {@link ReturnRefundAdminService}. The write operations are not transactional here: each one
 * runs in the {@code REQUIRES_NEW} transactions of {@link ReturnRefundTransactionalDelegate} (and,
 * for the retry, of {@link ReturnRefundService}), then the return is read back.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReturnRefundAdminServiceImp implements ReturnRefundAdminService {

    private final ReturnRequestRepository returnRequestRepository;
    private final ReturnRequestService returnRequestService;
    private final ReturnRefundTransactionalDelegate refundDelegate;
    private final ReturnRefundService returnRefundService;

    @Value("${cybertech.returns.refund-max-attempts:5}")
    private int maxAttempts;

    @Override
    @Transactional(readOnly = true)
    public Page<ReturnRefundFailureResponseDto> findRefundFailures(final Pageable pageable) {
        return returnRequestRepository.findRefundFailures(pageable).map(this::toFailureDto);
    }

    @Override
    public ReturnRequestResponseDto retryRefund(final UUID returnUuid) {
        refundDelegate.resetAttemptsWithinTransaction(returnUuid);
        final boolean accepted = returnRefundService.requestRefund(returnUuid);
        log.info("Return {}: admin retry of the refund {}", returnUuid, accepted ? "accepted by Stripe" : "failed again");
        return read(returnUuid);
    }

    @Override
    public ReturnRequestResponseDto markRefundedManually(final UUID returnUuid, final String note) {
        refundDelegate.markRefundedManuallyWithinTransaction(returnUuid, note);
        return read(returnUuid);
    }

    /** Read back in its own read-only transaction (the lazy items and order of the mapping). */
    private ReturnRequestResponseDto read(final UUID returnUuid) {
        return returnRequestService.getForAdmin(returnUuid);
    }

    private ReturnRefundFailureResponseDto toFailureDto(final ReturnRequestEntity returnRequest) {
        return ReturnRefundFailureResponseDto.builder()
                .returnUuid(returnRequest.getUuid())
                .orderUuid(returnRequest.getOrder() != null ? returnRequest.getOrder().getUuid() : null)
                .customerEmail(returnRequest.getUser() != null ? returnRequest.getUser().getEmail() : null)
                .refundMethod(ReturnRefundUtils.refundMethodOf(returnRequest))
                .refundAmount(returnRequest.getRefundAmount())
                .outstandingCardRefund(returnRequest.getOrder() != null
                        ? ReturnRefundUtils.outstandingRefund(returnRequest.getOrder(), returnRequest)
                        : ReturnRefundUtils.cardPartOf(returnRequest))
                .refundAttempts(returnRequest.getRefundAttempts())
                .maxAttempts(maxAttempts)
                .abandoned(returnRequest.getRefundAttempts() >= maxAttempts)
                .refundLastError(returnRequest.getRefundLastError())
                .acceptedAt(returnRequest.getAcceptedAt())
                .build();
    }
}
