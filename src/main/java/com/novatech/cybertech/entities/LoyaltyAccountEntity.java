package com.novatech.cybertech.entities;

import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;

/**
 * Loyalty points balance of a user: the points that can be spent now. Points of orders not yet
 * delivered are not here — they are computed from the orders themselves (see
 * {@code LoyaltyService#getMySummary}). Created on the first credit. {@code @Version}
 * (from {@link BaseEntity}) protects the balance against two concurrent movements.
 */
@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "loyaltyAccountTable",
        uniqueConstraints = @UniqueConstraint(name = "uk_loyalty_account_user", columnNames = "userId"))
@ToString(callSuper = true, exclude = "user")
@EqualsAndHashCode(callSuper = true, exclude = "user")
public class LoyaltyAccountEntity extends BaseEntity<Long> {

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "userId", nullable = false)
    private UserEntity user;

    /** Points available to spend: sum of the unexpired, unspent earned points. */
    @Column(name = "balance", nullable = false)
    private int balance;
}
