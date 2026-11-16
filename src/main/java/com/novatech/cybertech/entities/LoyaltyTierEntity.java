package com.novatech.cybertech.entities;

import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

/**
 * A loyalty reward: what a customer gets by spending {@link #requiredPoints} points on one
 * order. A reward is a percentage off the products, a fixed amount off (voucher), free shipping,
 * or a mix (e.g. 10 % + free shipping). Never combined with a discount campaign. Seeded by
 * {@code LoyaltyTierInitializer}.
 */
@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "loyaltyTierTable",
        uniqueConstraints = @UniqueConstraint(name = "uk_loyalty_tier_key", columnNames = "tierKey"))
@ToString(callSuper = true)
public class LoyaltyTierEntity extends BaseEntity<Long> {

    @Column(name = "tierKey", nullable = false, length = 50)
    private String tierKey;

    /** Customer-facing name of the reward. */
    @Column(name = "label", nullable = false, length = 100)
    private String label;


    /** Points needed to unlock the reward, and spent when it is used. */
    @Column(name = "requiredPoints", nullable = false)
    private int requiredPoints;

    /** Percentage off the products, or null. */
    @Column(name = "percentage", precision = 5, scale = 2)
    private BigDecimal percentage;

    /** Amount off the products (voucher), or null. */
    @Column(name = "fixedAmount", precision = 10, scale = 2)
    private BigDecimal fixedAmount;

    /** Products subtotal needed to use the reward, or null. */
    @Column(name = "minOrderAmount", precision = 10, scale = 2)
    private BigDecimal minOrderAmount;

    /** Cap of the amount off, or null. */
    @Column(name = "maxDiscountAmount", precision = 10, scale = 2)
    private BigDecimal maxDiscountAmount;

    @Column(name = "freeShipping", nullable = false)
    private boolean freeShipping;

    @Column(name = "active", nullable = false)
    private boolean active;
}
