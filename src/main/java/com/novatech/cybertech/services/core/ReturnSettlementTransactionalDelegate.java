package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.enums.ReturnInspectionDecision;

import java.util.UUID;

/**
 * Inspection of a received return and, when accepted, its settlement, in ONE new transaction
 * ({@code REQUIRES_NEW}: the admin endpoint calls it outside any transaction, the
 * auto-inspection tasklet once per return so that a failure only skips that return).
 *
 * <p>The order row is locked ({@code SELECT ... FOR UPDATE}) by the very first statement, for the
 * reason given on {@code ReturnRequestServiceImp#requestReturn}: on MySQL the snapshot of the
 * plain reads that follow (other returns, payments) is only taken once the lock is held, so two
 * settlements of the same order see each other and their refunds add up exactly.
 *
 * <p>Accepting settles the return:
 * <ol>
 *     <li>refund computed by {@code ReturnRefundCalculationUtils} (pro-rata discount, shipping on a
 *     total return, cap at the remaining net paid) and frozen on the return with its VAT breakdown;</li>
 *     <li>restock of the lines whose reason allows it ({@code WITHDRAWAL}, {@code WRONG_ITEM});</li>
 *     <li>loyalty points earned on the refunded products taken back; on a total return, the
 *     reward points the order spent given back ({@code restoreRedeemedPoints}, idempotent);</li>
 *     <li>{@code ReturnAcceptedEvent}: the Stripe refund is requested AFTER COMMIT, never inside
 *     this transaction (key {@code return-<returnUuid>}).</li>
 * </ol>
 * The discount usage of a total return is released when the order becomes {@code RETURNED}
 * (refund confirmed), {@code RETURNED} being one of the released statuses.
 */
public interface ReturnSettlementTransactionalDelegate {

    /**
     * Applies the inspection of a {@code RECEIVED} return.
     *
     * @param orderUuid     the return's order (locked first)
     * @param returnUuid    the return
     * @param decision      accept or refuse
     * @param refusalReason required on a refusal, ignored otherwise
     * @return the return after the inspection
     * @throws com.novatech.cybertech.exceptions.ReturnRequestNotFoundException         unknown return (or not of this order)
     * @throws com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException not {@code RECEIVED}
     */
    ReturnRequestResponseDto inspect(UUID orderUuid, UUID returnUuid, ReturnInspectionDecision decision, String refusalReason);
}
