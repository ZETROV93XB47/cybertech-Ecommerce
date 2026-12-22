package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.response.returns.ReturnRefundFailureResponseDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Admin follow-up of the card refunds of accepted returns that Stripe refused or could not be
 * reached for (returns 3/3, docs/returns.md). The retry job ({@code RetryReturnRefundsTasklet})
 * gives up after {@code cybertech.returns.refund-max-attempts}; an admin then retries it or
 * settles it outside Stripe.
 */
public interface ReturnRefundAdminService {

    /** Accepted returns whose refund failed at least once and is still not accepted by Stripe, oldest acceptance first by default. */
    Page<ReturnRefundFailureResponseDto> findRefundFailures(Pageable pageable);

    /**
     * Resets the failed attempts and requests the refund again now (same idempotency keys: Stripe
     * never refunds twice). A new failure is recorded as usual and the job retries it again.
     *
     * @return the return after the request ({@code refundRequestedAt} set when Stripe accepted it)
     * @throws com.novatech.cybertech.exceptions.ReturnRequestNotFoundException         unknown return
     * @throws com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException no refund to request
     */
    ReturnRequestResponseDto retryRefund(UUID returnUuid);

    /**
     * Records that the customer was refunded outside Stripe ({@code note}: how) and closes the
     * return as {@code REFUNDED}, as a Stripe confirmation would.
     *
     * @throws com.novatech.cybertech.exceptions.ReturnRequestNotFoundException         unknown return
     * @throws com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException no refund pending
     */
    ReturnRequestResponseDto markRefundedManually(UUID returnUuid, String note);
}
