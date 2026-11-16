package com.novatech.cybertech.repositories;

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

    /** The caller's points history, with the order loaded for its UUID. */
    @EntityGraph(attributePaths = "order")
    Page<LoyaltyTransactionEntity> findByAccount_User_KeycloakId(String keycloakId, Pageable pageable);

    /** The lot of {@code account} that expires first among those with unspent points. */
    Optional<LoyaltyTransactionEntity> findFirstByAccountAndTypeAndRemainingPointsGreaterThanOrderByExpiresAtAsc(
            LoyaltyAccountEntity account, LoyaltyTransactionType type, int remainingPoints);

    /**
     * Ids of the earned lots past their expiry date that still hold points, after {@code afterId}
     * in id order: the job reads them page by page with the last id of the previous page.
     */
    @Query("""
            SELECT t.id
            FROM   LoyaltyTransactionEntity t
            WHERE  t.type = com.novatech.cybertech.entities.enums.LoyaltyTransactionType.EARN
            AND    t.remainingPoints > 0
            AND    t.expiresAt <= :now
            AND    t.id > :afterId
            ORDER  BY t.id
            """)
    List<Long> findExpiredLotIdsAfter(@Param("now") LocalDateTime now, @Param("afterId") Long afterId, Pageable pageable);
}
