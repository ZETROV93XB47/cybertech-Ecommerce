package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.response.storecredit.StoreCreditSummaryResponseDto;
import com.novatech.cybertech.dto.response.storecredit.StoreCreditTransactionResponseDto;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.StoreCreditTransactionEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Store credit of a customer (lot C of the VAT 2/2 spec, docs/store-credit.md): earned by a return
 * refunded as store credit, valid {@code cybertech.store-credit.validity} (12 months), balance =
 * sum of the movements. Spending it on an order comes with lot C2.
 */
public interface StoreCreditService {

    /**
     * Credits the refund of an accepted {@code STORE_CREDIT} return to its customer, inside the
     * settlement transaction ({@code MANDATORY}). Idempotent: a return already credited returns
     * its lot. Nothing is written for a zero refund.
     *
     * @return the CREDIT lot, empty for a zero refund
     */
    Optional<StoreCreditTransactionEntity> creditForReturn(ReturnRequestEntity returnRequest);

    /** Balance and next expiry of the caller; zeros for a user who never got store credit. */
    StoreCreditSummaryResponseDto getMySummary(String keycloakId);

    /** Movements of the caller, newest first by default. */
    Page<StoreCreditTransactionResponseDto> getMyHistory(String keycloakId, Pageable pageable);

    /**
     * Expires the unspent amount of a lot past its expiry date, in its own transaction
     * ({@code REQUIRES_NEW}, called by {@code StoreCreditExpirationTasklet}): an EXPIRE row, rest
     * set to 0. Re-checked here, so an already expired or not yet due lot is left alone.
     *
     * @return the amount expired, 0 when nothing was due
     */
    BigDecimal expireLot(Long lotId, LocalDateTime now);
}
