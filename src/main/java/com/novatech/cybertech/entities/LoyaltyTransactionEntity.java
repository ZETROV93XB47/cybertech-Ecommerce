package com.novatech.cybertech.entities;

import com.novatech.cybertech.entities.enums.LoyaltyTransactionType;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;

import java.time.LocalDateTime;

/**
 * One movement of a loyalty account, kept as the customer's points history.
 *
 * <p>An {@link LoyaltyTransactionType#EARN} row is also a lot: {@link #remainingPoints} says how
 * many of its points are still unspent, {@link #expiresAt} when they expire. Spending consumes
 * the oldest lots first. The unique constraint on (order, type) makes crediting a delivered
 * order (and, later, redeeming or giving back points for an order) happen at most once;
 * MySQL allows several rows with a null order, so expiry rows are not affected.
 */
@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "loyaltyTransactionTable",
        uniqueConstraints = @UniqueConstraint(name = "uk_loyalty_tx_order_type", columnNames = {"orderId", "type"}),
        indexes = {
                @Index(name = "idx_loyalty_tx_account_occurred", columnList = "accountId, occurredAt"),
                @Index(name = "idx_loyalty_tx_lot_expiry", columnList = "type, remainingPoints, expiresAt")
        })
@ToString(callSuper = true, exclude = {"account", "order"})
@EqualsAndHashCode(callSuper = true, exclude = {"account", "order"})
public class LoyaltyTransactionEntity extends BaseEntity<Long> {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "accountId", nullable = false)
    private LoyaltyAccountEntity account;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20)
    private LoyaltyTransactionType type;

    /** Signed: positive for EARN / REDEEM_CANCELED, negative for REDEEM / EXPIRE. */
    @Column(name = "points", nullable = false)
    private int points;

    /** EARN lots only: points of this lot not yet spent or expired. Null on other types. */
    @Column(name = "remainingPoints")
    private Integer remainingPoints;

    /** EARN lots only: when the unspent points of this lot expire. */
    @Column(name = "expiresAt")
    private LocalDateTime expiresAt;

    @Column(name = "occurredAt", nullable = false)
    private LocalDateTime occurredAt;

    /** Order that earned, spent or got back the points; null for an expiry. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "orderId")
    private OrderEntity order;

    /** REDEEM / REDEEM_CANCELED: the tier whose reward was used. */
    @Column(name = "tierKey", length = 50)
    private String tierKey;
}
