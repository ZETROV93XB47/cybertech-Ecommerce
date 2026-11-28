package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.request.returns.ReturnRequestCreateDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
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
 *     <li>next: the inspection ({@code RECEIVED → ACCEPTED | REFUSED_AFTER_INSPECTION}), then the
 *     refund, restock and loyalty / discount adjustments ({@code ACCEPTED → REFUNDED}, order
 *     {@code RETURNED} / {@code REFUNDED}).</li>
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
}
