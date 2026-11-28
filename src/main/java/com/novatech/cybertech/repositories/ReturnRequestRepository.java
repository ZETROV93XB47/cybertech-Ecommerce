package com.novatech.cybertech.repositories;

import com.novatech.cybertech.dto.data.ReturnedQuantity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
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
}
