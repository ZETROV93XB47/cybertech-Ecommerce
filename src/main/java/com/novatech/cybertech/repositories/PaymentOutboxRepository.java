package com.novatech.cybertech.repositories;

import com.novatech.cybertech.entities.PaymentOutboxEntity;
import com.novatech.cybertech.entities.enums.OutboxStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentOutboxRepository extends CrudBaseRepository<PaymentOutboxEntity, Long> {

    /**
     * {@code SELECT ... FOR UPDATE} on the outbox row: the AFTER_COMMIT listener and the recovery
     * job both apply a row through it, so the second one waits for the first to commit, then sees
     * the row DONE and does nothing.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM PaymentOutboxEntity r WHERE r.uuid = :uuid")
    Optional<PaymentOutboxEntity> lockByUuid(@Param("uuid") UUID uuid);

    /** Uuids of the rows in {@code status} due at {@code now} (grace delay / backoff over), oldest first. */
    @Query("""
            SELECT r.uuid FROM PaymentOutboxEntity r
            WHERE  r.status = :status
            AND    r.nextAttemptAt <= :now
            ORDER  BY r.createdAt ASC
            """)
    List<UUID> findDueUuids(@Param("status") OutboxStatus status, @Param("now") LocalDateTime now, Pageable pageable);
}
