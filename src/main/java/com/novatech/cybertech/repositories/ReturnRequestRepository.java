package com.novatech.cybertech.repositories;

import com.novatech.cybertech.dto.data.ReturnInspectionCandidate;
import com.novatech.cybertech.dto.data.ReturnedQuantity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ReturnRequestRepository extends CrudBaseRepository<ReturnRequestEntity, Long> {

    /** The caller's returns ("my returns" page). */
    @EntityGraph(attributePaths = "order")
    Page<ReturnRequestEntity> findByUser_KeycloakId(String keycloakId, Pageable pageable);

    /** One of the caller's returns; empty when it does not exist or belongs to someone else. */
    @EntityGraph(attributePaths = "order")
    Optional<ReturnRequestEntity> findByUuidAndUser_KeycloakId(UUID uuid, String keycloakId);

    /** Admin listing, optionally restricted to {@code statuses} ({@code null} = every status). */
    @EntityGraph(attributePaths = "order")
    @Query("""
            SELECT r
            FROM   ReturnRequestEntity r
            WHERE  (:statuses IS NULL OR r.status IN :statuses)
            """)
    Page<ReturnRequestEntity> findAllByOptionalStatuses(@Param("statuses") Collection<ReturnStatus> statuses, Pageable pageable);

    /**
     * Units of each line of the order already in its returns, except those in {@code excluded}
     * (a rejected return gives its units back). Read after the order row lock taken by
     * {@code ReturnRequestServiceImp#requestReturn}, see there.
     */
    @Query("""
            SELECT new com.novatech.cybertech.dto.data.ReturnedQuantity(i.orderItem.id, SUM(i.quantity))
            FROM   ReturnItemEntity i
            WHERE  i.returnRequest.order.id = :orderId
            AND    i.returnRequest.status NOT IN :excluded
            GROUP  BY i.orderItem.id
            """)
    List<ReturnedQuantity> sumReturnedQuantitiesByOrderItem(@Param("orderId") Long orderId,
                                                            @Param("excluded") Collection<ReturnStatus> excluded);

    /**
     * Ids of the {@code APPROVED} returns approved at or before {@code approvedBefore}, for
     * {@code ReceiveApprovedReturnsTasklet}.
     */
    @Query("""
            SELECT r.id FROM ReturnRequestEntity r
            WHERE  r.status = com.novatech.cybertech.entities.enums.ReturnStatus.APPROVED
            AND    r.approvedAt <= :approvedBefore
            ORDER  BY r.id
            """)
    List<Long> findApprovedIdsBefore(@Param("approvedBefore") LocalDateTime approvedBefore);

    /**
     * {@code SELECT ... FOR UPDATE} on the return row: serialises two refund requests of the same
     * return (AFTER_COMMIT listener and {@code RetryReturnRefundsTasklet}).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM ReturnRequestEntity r WHERE r.uuid = :uuid")
    Optional<ReturnRequestEntity> lockByUuid(@Param("uuid") UUID uuid);

    /** The order of a return, read before the settlement locks that order first thing in its own transaction. */
    @Query("SELECT r.order.uuid FROM ReturnRequestEntity r WHERE r.uuid = :uuid")
    Optional<UUID> findOrderUuidByUuid(@Param("uuid") UUID uuid);

    /** Every return of an order (settlement accounting, refund confirmation). */
    List<ReturnRequestEntity> findByOrder_Id(Long orderId);

    /** {@code RECEIVED} returns received at or before {@code receivedBefore}, for {@code AutoInspectReturnsTasklet}. */
    @Query("""
            SELECT new com.novatech.cybertech.dto.data.ReturnInspectionCandidate(r.uuid, r.order.uuid, r.comment)
            FROM   ReturnRequestEntity r
            WHERE  r.status = com.novatech.cybertech.entities.enums.ReturnStatus.RECEIVED
            AND    r.receivedAt <= :receivedBefore
            ORDER  BY r.id
            """)
    List<ReturnInspectionCandidate> findInspectionCandidates(@Param("receivedBefore") LocalDateTime receivedBefore);

    /**
     * {@code ACCEPTED} returns accepted at or before {@code acceptedBefore} whose refund Stripe has
     * not accepted yet, with fewer than {@code maxAttempts} failed requests ({@code RetryReturnRefundsTasklet}).
     */
    @Query("""
            SELECT r.uuid FROM ReturnRequestEntity r
            WHERE  r.status = com.novatech.cybertech.entities.enums.ReturnStatus.ACCEPTED
            AND    r.refundRequestedAt IS NULL
            AND    r.acceptedAt <= :acceptedBefore
            AND    r.refundAttempts < :maxAttempts
            ORDER  BY r.id
            """)
    List<UUID> findUnrequestedRefundUuids(@Param("acceptedBefore") LocalDateTime acceptedBefore, @Param("maxAttempts") int maxAttempts);

    /**
     * {@code ACCEPTED} returns whose refund Stripe has not accepted yet after at least one failed
     * request, abandoned by the retry job or not (admin follow-up, returns 3/3).
     */
    @Query(value = """
            SELECT r FROM ReturnRequestEntity r
            WHERE  r.status = com.novatech.cybertech.entities.enums.ReturnStatus.ACCEPTED
            AND    r.refundRequestedAt IS NULL
            AND    r.refundAttempts > 0
            """, countQuery = """
            SELECT COUNT(r) FROM ReturnRequestEntity r
            WHERE  r.status = com.novatech.cybertech.entities.enums.ReturnStatus.ACCEPTED
            AND    r.refundRequestedAt IS NULL
            AND    r.refundAttempts > 0
            """)
    Page<ReturnRequestEntity> findRefundFailures(Pageable pageable);

    /**
     * Orders of the {@code ACCEPTED} returns whose refund Stripe accepted at or before
     * {@code requestedBefore} but whose {@code charge.refunded} never confirmed it ({@code RetryReturnRefundsTasklet}).
     */
    @Query("""
            SELECT DISTINCT r.order.uuid FROM ReturnRequestEntity r
            WHERE  r.status = com.novatech.cybertech.entities.enums.ReturnStatus.ACCEPTED
            AND    r.refundRequestedAt <= :requestedBefore
            """)
    List<UUID> findOrderUuidsOfUnconfirmedRefunds(@Param("requestedBefore") LocalDateTime requestedBefore);
}
