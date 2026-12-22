package com.novatech.cybertech.repositories;

import com.novatech.cybertech.entities.StoreCreditTransactionEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface StoreCreditTransactionRepository extends JpaRepository<StoreCreditTransactionEntity, Long> {

    Optional<StoreCreditTransactionEntity> findByReturnRequest_Id(Long returnRequestId);

    /** Balance of the user: sum of every movement, 0 without any. */
    @Query("""
            SELECT COALESCE(SUM(t.amount), 0)
            FROM   StoreCreditTransactionEntity t
            WHERE  t.user.keycloakId = :keycloakId
            """)
    BigDecimal balanceOf(@Param("keycloakId") String keycloakId);

    /** Unspent lots of the user not expired yet, the one expiring first first. */
    @Query("""
            SELECT t
            FROM   StoreCreditTransactionEntity t
            WHERE  t.user.keycloakId = :keycloakId
            AND    t.type = com.novatech.cybertech.entities.enums.StoreCreditTransactionType.CREDIT
            AND    t.remainingAmount > 0
            AND    t.expiresAt > :now
            ORDER  BY t.expiresAt, t.id
            """)
    List<StoreCreditTransactionEntity> findLiveLots(@Param("keycloakId") String keycloakId, @Param("now") LocalDateTime now);

    /**
     * {@link #findLiveLots} with a row lock held until the transaction ends: two spends of the same
     * customer (or a spend and the expiry job) cannot take the same euros twice.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT t
            FROM   StoreCreditTransactionEntity t
            WHERE  t.user.keycloakId = :keycloakId
            AND    t.type = com.novatech.cybertech.entities.enums.StoreCreditTransactionType.CREDIT
            AND    t.remainingAmount > 0
            AND    t.expiresAt > :now
            ORDER  BY t.expiresAt, t.id
            """)
    List<StoreCreditTransactionEntity> lockLiveLots(@Param("keycloakId") String keycloakId, @Param("now") LocalDateTime now);

    /** A lot, locked until the transaction ends (restore, expiry). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM StoreCreditTransactionEntity t WHERE t.id = :id")
    Optional<StoreCreditTransactionEntity> lockById(@Param("id") Long id);

    /** USE and RESTORE movements of an order. */
    @Query("""
            SELECT t
            FROM   StoreCreditTransactionEntity t
            WHERE  t.order.id = :orderId
            AND    t.type IN (com.novatech.cybertech.entities.enums.StoreCreditTransactionType.USE,
                              com.novatech.cybertech.entities.enums.StoreCreditTransactionType.RESTORE)
            """)
    List<StoreCreditTransactionEntity> findOrderMovements(@Param("orderId") Long orderId);

    Page<StoreCreditTransactionEntity> findByUser_KeycloakId(String keycloakId, Pageable pageable);

    /** Ids of the lots with an unspent amount past their expiry, after {@code afterId} (keyset pages). */
    @Query("""
            SELECT t.id
            FROM   StoreCreditTransactionEntity t
            WHERE  t.type = com.novatech.cybertech.entities.enums.StoreCreditTransactionType.CREDIT
            AND    t.remainingAmount > 0
            AND    t.expiresAt <= :now
            AND    t.id > :afterId
            ORDER  BY t.id
            """)
    List<Long> findExpiredLotIdsAfter(@Param("now") LocalDateTime now, @Param("afterId") Long afterId, Pageable pageable);
}
