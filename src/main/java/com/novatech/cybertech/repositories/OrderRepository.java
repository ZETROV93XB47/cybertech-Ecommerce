package com.novatech.cybertech.repositories;

import com.novatech.cybertech.entities.OrderEntity;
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
public interface OrderRepository extends CrudBaseRepository<OrderEntity, Long> {
    List<OrderEntity> findAllByUuid(final UUID userUuid);

    List<OrderEntity> getAllByStatusIs(OrderStatus status);

    List<OrderEntity> findByStatusAndOrderDateBefore(OrderStatus status, LocalDateTime date);

    List<OrderEntity> findByStatus(OrderStatus status);

    /**
     * PAID orders whose modification window is over: paid at or before {@code paidBefore}. Rows
     * with a null {@code paidAt} (paid before the column existed) count as already past the window.
     */
    @Query("SELECT o FROM OrderEntity o WHERE o.status = :status AND (o.paidAt IS NULL OR o.paidAt <= :paidBefore)")
    List<OrderEntity> findByStatusPaidBefore(@Param("status") OrderStatus status, @Param("paidBefore") LocalDateTime paidBefore);

    /**
     * Ids of the {@code SHIPPED} orders handed to the carrier at or before {@code shippedBefore},
     * for {@code DeliverShippedOrdersTasklet}. A null {@code shippedAt} (shipped before the column
     * existed) counts as past the delay.
     */
    @Query("""
            SELECT o.id FROM OrderEntity o
            WHERE  o.status = com.novatech.cybertech.entities.enums.OrderStatus.SHIPPED
            AND    (o.shippedAt IS NULL OR o.shippedAt <= :shippedBefore)
            ORDER  BY o.id
            """)
    List<Long> findShippedIdsBefore(@Param("shippedBefore") LocalDateTime shippedBefore);

    /** The user's orders in {@code statuses}, newest first (loyalty points still pending). */
    @Query("""
            SELECT o FROM OrderEntity o
            WHERE  o.userEntity.keycloakId = :keycloakId
            AND    o.status IN :statuses
            ORDER  BY o.orderDate DESC
            """)
    List<OrderEntity> findByKeycloakIdAndStatusIn(@Param("keycloakId") String keycloakId,
                                                  @Param("statuses") Collection<OrderStatus> statuses);

    /**
     * {@code SELECT ... FOR UPDATE} on the order row — mirrors {@link ProductRepository#lockByUuid}.
     * Used by {@code updateOrder} so two concurrent updates of the same order (double submit) are
     * serialised: the second one waits, then re-reads the payments the first one recorded, instead
     * of both charging the customer for the same complement.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM OrderEntity o WHERE o.uuid = :uuid")
    Optional<OrderEntity> lockByUuid(@Param("uuid") UUID uuid);

    /**
     * Loads, in a single SQL round-trip, every order that belongs to the user identified by
     * {@code keycloakId} and whose status is in {@code statuses}, eagerly joining its order
     * items and the products they reference. Used by the "reviewable products" endpoint to
     * avoid the N+M lazy-load chain triggered by walking {@code order.getOrderItemEntities()}
     * and {@code item.getProductEntity()} in memory.
     */
    @Query("""
            SELECT DISTINCT o
            FROM   OrderEntity o
            LEFT   JOIN FETCH o.orderItemEntities oi
            LEFT   JOIN FETCH oi.productEntity
            WHERE  o.userEntity.keycloakId = :keycloakId
            AND    o.status IN :statuses
            """)
    List<OrderEntity> findReviewableOrdersWithItemsByKeycloakIdAndStatusIn(
            @Param("keycloakId") String keycloakId,
            @Param("statuses") Collection<OrderStatus> statuses);

    /**
     * Frontend-gap #1 — paginated listing of every order belonging to the authenticated user
     * (resolved via {@code keycloakId}), optionally filtered by an explicit status set.
     *
     * <p>When {@code statuses} is {@code null} the WHERE clause short-circuits the second
     * predicate (no JPQL conditional needed thanks to the {@code :statuses IS NULL OR ...}
     * idiom), so callers can pass {@code null} to retrieve every order regardless of state.
     * The query mirrors the J1 pattern: a single round-trip backed by a count(*) sibling
     * automatically derived by Spring Data for {@link Page}.</p>
     */
    @Query("""
            SELECT o
            FROM   OrderEntity o
            WHERE  o.userEntity.keycloakId = :keycloakId
            AND    (:statuses IS NULL OR o.status IN :statuses)
            """)
    Page<OrderEntity> findByUserKeycloakIdAndOptionalStatuses(
            @Param("keycloakId") String keycloakId,
            @Param("statuses") Collection<OrderStatus> statuses,
            Pageable pageable);

    /**
     * Frontend-gap #2 — admin paginated listing with optional filters on status set and
     * user keycloakId. Both predicates are nullable so the same JPQL backs the
     * {@code GET /services/admin/management/order/get/all} endpoint regardless of the
     * combination of query params actually supplied by the admin UI.
     */
    @Query("""
            SELECT o
            FROM   OrderEntity o
            WHERE  (:statuses IS NULL OR o.status IN :statuses)
            AND    (:userKeycloakId IS NULL OR o.userEntity.keycloakId = :userKeycloakId)
            """)
    Page<OrderEntity> findAllByOptionalStatusesAndUserKeycloakId(
            @Param("statuses") Collection<OrderStatus> statuses,
            @Param("userKeycloakId") String userKeycloakId,
            Pageable pageable);

    /**
     * Batch-hydrates {@code orderItemEntities} and their {@code productEntity} for a set of
     * already-loaded order ids, in one round trip. Meant to run right after a paginated finder
     * above (same persistence context / transaction): Hibernate merges the fetched collections
     * onto the SAME managed {@link OrderEntity} instances the caller already holds, so there is
     * nothing to reassign — this turns the page's N (items) + N*M (products) lazy-load chain into
     * exactly one extra query, mirroring {@link #findReviewableOrdersWithItemsByKeycloakIdAndStatusIn}.
     */
    @Query("""
            SELECT DISTINCT o
            FROM   OrderEntity o
            LEFT   JOIN FETCH o.orderItemEntities oi
            LEFT   JOIN FETCH oi.productEntity
            WHERE  o.id IN :orderIds
            """)
    List<OrderEntity> hydrateItemsAndProductsByIdIn(@Param("orderIds") Collection<Long> orderIds);

    /**
     * Orders of one user placed with {@code discountKey} where the discount was actually granted,
     * excluding {@code releasedStatuses} (canceled / refunded orders give the use back). Orders
     * placed before the price breakdown existed ({@code discountAmount} null) are counted.
     */
    @Query("""
            SELECT COUNT(o)
            FROM   OrderEntity o
            WHERE  o.userEntity.id = :userId
              AND  o.discountKey = :discountKey
              AND  (o.discountAmount IS NULL OR o.discountAmount > 0)
              AND  o.status NOT IN :releasedStatuses
            """)
    long countDiscountUses(@Param("userId") Long userId,
                           @Param("discountKey") String discountKey,
                           @Param("releasedStatuses") Collection<OrderStatus> releasedStatuses);
}
