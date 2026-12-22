package com.novatech.cybertech.entities;

import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;

/**
 * Points a reward took from one lot: a REDEEM movement spends one or more lots (those that expire
 * first first), and each lot it touched gets one row. Canceling the order gives the points back to
 * these same lots, so they keep their original expiry date.
 */
@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "loyaltyRedemptionLotTable",
        indexes = @Index(name = "idx_loyalty_redemption_lot_redemption", columnList = "redemptionId"))
@ToString(callSuper = true, exclude = {"redemption", "lot"})
@EqualsAndHashCode(callSuper = true, exclude = {"redemption", "lot"})
public class LoyaltyRedemptionLotEntity extends BaseEntity<Long> {

    /** The REDEEM movement. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "redemptionId", nullable = false)
    private LoyaltyTransactionEntity redemption;

    /** The lot the points were taken from (an EARN movement). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lotId", nullable = false)
    private LoyaltyTransactionEntity lot;

    /** Points taken from {@link #lot}, always positive. */
    @Column(name = "points", nullable = false)
    private int points;
}
