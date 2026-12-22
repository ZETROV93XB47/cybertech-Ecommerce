package com.novatech.cybertech.repositories;

import org.springframework.data.jpa.repository.Modifying;
import com.novatech.cybertech.entities.LoyaltyAccountEntity;
import com.novatech.cybertech.entities.LoyaltyTransactionEntity;
import com.novatech.cybertech.entities.enums.LoyaltyTransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface LoyaltyTransactionRepository extends CrudBaseRepository<LoyaltyTransactionEntity, Long> {

    boolean existsByOrder_IdAndType(Long orderId, LoyaltyTransactionType type);

    /** The caller's points history, with the order (or the return and its order, RETURN rows) loaded for its UUID. */
    @EntityGraph(attributePaths = {"order", "returnRequest", "returnRequest.order"})
    Page<LoyaltyTransactionEntity> findByAccount_User_KeycloakId(String keycloakId, Pageable pageable);

    Optional<LoyaltyTransactionEntity> findByOrder_IdAndType(Long orderId, LoyaltyTransactionType type);

    /** {@code true} once the RETURN movement of this return is recorded (at most one per return). */
    boolean existsByReturnRequest_Id(Long returnRequestId);

    /**
     * The lot of {@code account} that expires first among those with unspent points. A lot is
     * any movement with {@code remainingPoints} (EARN, and REDEEM_CANCELED for points given back).
     */
    Optional<LoyaltyTransactionEntity> findFirstByAccountAndRemainingPointsGreaterThanOrderByExpiresAtAsc(
            LoyaltyAccountEntity account, int remainingPoints);

    /** Lots of {@code account} with unspent points, the first to expire first: spent in this order. */
    List<LoyaltyTransactionEntity> findByAccountAndRemainingPointsGreaterThanOrderByExpiresAtAscIdAsc(
            LoyaltyAccountEntity account, int remainingPoints);

    /** Unlinks the movements of an order about to be deleted: the history keeps them, without order. */
    @Modifying
    @Query("UPDATE LoyaltyTransactionEntity t SET t.order = NULL WHERE t.order.id = :orderId")
    int detachOrder(@Param("orderId") Long orderId);

    /**
     * Ids of the lots past their expiry date that still hold points, after {@code afterId} in id
     * order: the job reads them page by page with the last id of the previous page.
     */
    @Query("""
            SELECT t.id
            FROM   LoyaltyTransactionEntity t
            WHERE  t.remainingPoints > 0
            AND    t.expiresAt <= :now
            AND    t.id > :afterId
            ORDER  BY t.id
            """)
    List<Long> findExpiredLotIdsAfter(@Param("now") LocalDateTime now, @Param("afterId") Long afterId, Pageable pageable);
}
