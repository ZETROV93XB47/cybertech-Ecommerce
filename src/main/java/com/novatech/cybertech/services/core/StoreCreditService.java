package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.response.storecredit.StoreCreditSummaryResponseDto;
import com.novatech.cybertech.dto.response.storecredit.StoreCreditTransactionResponseDto;
import com.novatech.cybertech.entities.OrderEntity;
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
 * sum of the movements. Spent on an order as a means of payment (lot C2): the card pays the rest,
 * and what an order no longer needs (canceled, reduced, refunded) goes back to the lots it came from.
 */
public interface StoreCreditService {

    /**
     * Credits the refund of an accepted {@code STORE_CREDIT} return to its customer, inside the
     * settlement transaction ({@code MANDATORY}), minus the part already given back to the
     * order's own store credit ({@code storeCreditRestoredAmount}, lot C2b). Idempotent: a return
     * already credited returns its lot. Nothing is written for a zero amount.
     *
     * @return the CREDIT lot, empty for a zero refund
     */
    Optional<StoreCreditTransactionEntity> creditForReturn(ReturnRequestEntity returnRequest);

    /** What the customer can spend now: the unspent amount of the lots not expired yet. */
    BigDecimal availableBalance(String keycloakId);

    /**
     * Spends up to {@code max} of the customer's store credit on {@code order}, inside the order's
     * transaction ({@code MANDATORY}): the lots expiring first are taken first, locked until the
     * transaction ends (no double spend), one USE row per lot. Adds the amount taken to
     * {@code order.storeCreditAmount}.
     *
     * @return the amount taken, 0 without credit
     */
    BigDecimal spendOnOrder(OrderEntity order, BigDecimal max);

    /**
     * Gives back up to {@code amount} of the store credit spent on {@code order} to the lots it came
     * from (those expiring last first; a lot keeps its expiry date, so an amount given back to an
     * expired lot expires at the next run of the job). Lowers {@code order.storeCreditAmount}.
     *
     * @return the amount given back, 0 when the order has none left
     */
    BigDecimal restoreForOrder(OrderEntity order, BigDecimal amount);

    /** {@link #restoreForOrder} of everything the order still holds. Idempotent. */
    BigDecimal restoreAllForOrder(OrderEntity order);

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
