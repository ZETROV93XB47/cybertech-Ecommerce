package com.novatech.cybertech.repositories;

import com.novatech.cybertech.entities.ProductEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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
public interface ProductRepository extends CrudBaseRepository<ProductEntity, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM ProductEntity p WHERE p.uuid = :uuid")
    Optional<ProductEntity> lockByUuid(UUID uuid);

    /**
     * Product ids by sales rank: units of the orders in {@code soldStatuses} only (a canceled,
     * refunded or unpaid order sells nothing). The LEFT JOINs keep the products never sold, at
     * the end (rank 0), and {@code p.id} breaks ties so pages are stable. The status filter sits in
     * the CASE rather than in an ON clause: same result (non-matching items add nothing), and it
     * avoids an extra condition on the to-one join that Hibernate could rewrite onto the FK column.
     * Ordering is semantic, so it's fixed inside the query — Pageable's Sort is ignored here.
     * Read through {@code BestSellerService} (cached), not directly.
     */
    @Query(
            value = """
                    SELECT p.id
                    FROM ProductEntity p
                    LEFT JOIN p.orderItemEntities oi
                    LEFT JOIN oi.orderEntity o
                    GROUP BY p.id
                    ORDER BY COALESCE(SUM(CASE WHEN o.status IN :soldStatuses THEN oi.quantity END), 0) DESC, p.id
                    """,
            countQuery = "SELECT COUNT(p) FROM ProductEntity p"
    )
    Page<Long> findBestSellerIds(@Param("soldStatuses") Collection<OrderStatus> soldStatuses, Pageable pageable);

    /**
     * Incremental Gorse sync (keyset page): products updated after the cursor
     * ({@code updatedAt}, {@code id}), in that order. {@code GorseSyncTasklet} passes the last row of
     * the previous page as the cursor, so rows updated during the run are not skipped.
     */
    @Query("""
            SELECT p
            FROM   ProductEntity p
            WHERE  p.updatedAt > :updatedAt
            OR     (p.updatedAt = :updatedAt AND p.id > :id)
            ORDER  BY p.updatedAt, p.id
            """)
    List<ProductEntity> findByUpdatedAtAfterCursor(@Param("updatedAt") LocalDateTime updatedAt, @Param("id") Long id, Pageable pageable);
}
