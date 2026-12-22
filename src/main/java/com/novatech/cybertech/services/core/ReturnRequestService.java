package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.request.returns.ReturnRequestCreateDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.enums.ReturnInspectionDecision;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Set;
import java.util.UUID;

/**
 * Product returns of delivered orders. Lifecycle ({@link ReturnStatus}):
 * <ul>
 *     <li>{@link #requestReturn}: {@code REQUESTED}, or straight {@code APPROVED} for a withdrawal;</li>
 *     <li>{@link #approve} / {@link #reject} (admin): {@code REQUESTED → APPROVED | REJECTED};</li>
 *     <li>{@code APPROVED → RECEIVED}: the simulated transit, {@code RETURNS_UPDATE_JOB}
 *     ({@code ReceiveReturnTransactionalDelegate});</li>
 *     <li>{@link #inspect} (admin, or the simulated auto-inspection): {@code RECEIVED → ACCEPTED | REFUSED_AFTER_INSPECTION}; the
 *     acceptance settles the return (refund, restock, loyalty), the refund confirmation makes it {@code REFUNDED} (order
 *     {@code RETURNED} on a total return, still {@code DELIVERED} on a partial one).</li>
 * </ul>
 */
public interface ReturnRequestService {

    /**
     * Creates the caller's return for some units of a delivered order, within
     * {@code cybertech.returns.window} after delivery. A {@code WITHDRAWAL} is approved at once
     * (return label issued); any other reason waits for an admin.
     *
     * @throws com.novatech.cybertech.exceptions.OrderNotFoundException             unknown order
     * @throws com.novatech.cybertech.exceptions.OrderDoesntBelongsToUserException  order of another user
     * @throws com.novatech.cybertech.exceptions.OrderNotReturnableException        order not {@code DELIVERED}
     * @throws com.novatech.cybertech.exceptions.ReturnWindowExpiredException       window over
     * @throws com.novatech.cybertech.exceptions.ReturnItemNotInOrderException      a line of another order
     * @throws com.novatech.cybertech.exceptions.ReturnQuantityExceededException    more units than left to return
     */
    ReturnRequestResponseDto requestReturn(String keycloakId, ReturnRequestCreateDto request);

    /** The caller's returns, every status. */
    Page<ReturnRequestResponseDto> findMine(String keycloakId, Pageable pageable);

    /**
     * One of the caller's returns.
     *
     * @throws com.novatech.cybertech.exceptions.ReturnRequestNotFoundException unknown, or another user's
     */
    ReturnRequestResponseDto getMine(String keycloakId, UUID returnUuid);

    /**
     * Any return, for the admins.
     *
     * @throws com.novatech.cybertech.exceptions.ReturnRequestNotFoundException unknown return
     */
    ReturnRequestResponseDto getForAdmin(UUID returnUuid);

    /** Admin listing, optionally restricted to {@code statuses} ({@code null} or empty = all). */
    Page<ReturnRequestResponseDto> findAll(Set<ReturnStatus> statuses, Pageable pageable);

    /**
     * Admin: {@code REQUESTED → APPROVED}, issues the return label.
     *
     * @throws com.novatech.cybertech.exceptions.ReturnRequestNotFoundException          unknown return
     * @throws com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException  not {@code REQUESTED}
     */
    ReturnRequestResponseDto approve(UUID returnUuid);

    /**
     * Admin: {@code REQUESTED → REJECTED} with the reason shown to the customer. The units can be
     * returned again.
     *
     * @throws com.novatech.cybertech.exceptions.ReturnRequestNotFoundException          unknown return
     * @throws com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException  not {@code REQUESTED}
     */
    ReturnRequestResponseDto reject(UUID returnUuid, String rejectionReason);

    /**
     * Admin (or the simulated auto-inspection): {@code RECEIVED → ACCEPTED | REFUSED_AFTER_INSPECTION}.
     * Accepting settles the return (refund, restock by reason, loyalty, see
     * {@link ReturnSettlementTransactionalDelegate}); the Stripe refund is requested after commit.
     *
     * @param refusalReason required on {@code REFUSE} (checked by the request DTO), ignored on {@code ACCEPT}
     * @throws com.novatech.cybertech.exceptions.ReturnRequestNotFoundException          unknown return
     * @throws com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException  not {@code RECEIVED}
     */
    ReturnRequestResponseDto inspect(UUID returnUuid, ReturnInspectionDecision decision, String refusalReason);
}
