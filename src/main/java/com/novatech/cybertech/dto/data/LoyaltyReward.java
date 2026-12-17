package com.novatech.cybertech.dto.data;

/**
 * A loyalty reward the customer asked for and can pay: the tier, its cost in points and the
 * discount terms it grants, priced like a campaign but with discountKey {@code LOYALTY_<tierKey>}.
 *
 * @param tierKey        the tier used.
 * @param requiredPoints points spent when the order is placed.
 * @param terms          discount terms of the reward (percentage or fixed amount, free shipping).
 */
public record LoyaltyReward(String tierKey, int requiredPoints, DiscountContext terms) {
}
