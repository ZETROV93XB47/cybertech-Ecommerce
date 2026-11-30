package com.novatech.cybertech.repositories;

import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentAttemptRepository extends CrudBaseRepository<PaymentEntity, Long> {
    List<PaymentEntity> findByStatus(PaymentAttemptStatus status);
    Optional<PaymentEntity> findByIdempotencyKey(String idempotencyKey);
    boolean existsByOrderEntity_UuidAndStatus(UUID orderUuid, PaymentAttemptStatus status);
    Optional<PaymentEntity> findByStripePaymentID(String stripePaymentID);
    Optional<PaymentEntity> findByProviderEventId(String providerEventId);

    /** Number of refund attempts already recorded against {@code originalPayment} (any status). */
    long countByOriginalPayment(PaymentEntity originalPayment);

    /**
     * {@code true} when the LATEST PAYMENT attempt of the order (see
     * {@code OrderPaymentUtils#latestPaymentAttempt}: latest {@code createdAt}, then highest id) is
     * {@code SUCCESS}: the customer has been charged for the order's current content, whatever its
     * status says. Used to keep the stock reservation of an order whose payment succeeded but which
     * is not PAID yet (outbox row still pending).
     */
    @Query("""
            SELECT CASE WHEN COUNT(p) > 0 THEN true ELSE false END
            FROM   PaymentEntity p
            WHERE  p.orderEntity.uuid = :orderUuid
            AND    p.transactionType = com.novatech.cybertech.entities.enums.TransactionType.PAYMENT
            AND    p.status = com.novatech.cybertech.entities.enums.PaymentAttemptStatus.SUCCESS
            AND    NOT EXISTS (SELECT p2.id FROM PaymentEntity p2
                               WHERE  p2.orderEntity = p.orderEntity
                               AND    p2.transactionType = com.novatech.cybertech.entities.enums.TransactionType.PAYMENT
                               AND    (p2.createdAt > p.createdAt OR (p2.createdAt = p.createdAt AND p2.id > p.id)))
            """)
    boolean isLatestPaymentCaptured(@Param("orderUuid") UUID orderUuid);

    /**
     * Captured payments the order never caught up with: the LATEST PAYMENT attempt of an order in
     * {@code orderStatuses} is {@code SUCCESS} since before {@code capturedBefore}, and no
     * SUCCEEDED payment-outbox row exists for its PaymentIntent. Orders left like this before the
     * payment outbox existed (lost AFTER_COMMIT listener, webhook never delivered): the recovery
     * job moves them to PAID. The order is fetched with the payment.
     */
    @Query("""
            SELECT p FROM PaymentEntity p
            JOIN   FETCH p.orderEntity o
            WHERE  o.status IN :orderStatuses
            AND    p.transactionType = com.novatech.cybertech.entities.enums.TransactionType.PAYMENT
            AND    p.status = com.novatech.cybertech.entities.enums.PaymentAttemptStatus.SUCCESS
            AND    p.stripePaymentID IS NOT NULL
            AND    p.updatedAt <= :capturedBefore
            AND    NOT EXISTS (SELECT p2.id FROM PaymentEntity p2
                               WHERE  p2.orderEntity = o
                               AND    p2.transactionType = com.novatech.cybertech.entities.enums.TransactionType.PAYMENT
                               AND    (p2.createdAt > p.createdAt OR (p2.createdAt = p.createdAt AND p2.id > p.id)))
            AND    NOT EXISTS (SELECT r.id FROM PaymentOutboxEntity r
                               WHERE  r.stripeObjectId = p.stripePaymentID
                               AND    r.eventType = com.novatech.cybertech.entities.enums.PaymentOutboxEventType.SUCCEEDED)
            ORDER  BY p.id
            """)
    List<PaymentEntity> findCapturedPaymentsOfUnpaidOrders(@Param("orderStatuses") Collection<OrderStatus> orderStatuses,
                                                           @Param("capturedBefore") LocalDateTime capturedBefore,
                                                           Pageable pageable);
}
