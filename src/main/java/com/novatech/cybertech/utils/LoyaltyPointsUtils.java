package com.novatech.cybertech.utils;

import com.novatech.cybertech.entities.OrderEntity;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * How many loyalty points an order is worth: 1 point per euro paid for the products, after the
 * discount and without shipping, rounded down. Shared by the credit at delivery and the
 * "pending" display, so both always agree.
 */
public final class LoyaltyPointsUtils {

    private LoyaltyPointsUtils() {
    }

    /**
     * Points earned by {@code order}. Orders placed before the price breakdown existed (null
     * subtotal) fall back to their total, shipping included.
     *
     * @param order the order, priced
     * @return the points, never negative
     */
    public static int pointsFor(final OrderEntity order) {
        final BigDecimal paidForProducts;
        if (order.getSubtotalAmount() != null) {
            final BigDecimal discount = order.getDiscountAmount() != null ? order.getDiscountAmount() : BigDecimal.ZERO;
            paidForProducts = order.getSubtotalAmount().subtract(discount);
        } else if (order.getTotalAmount() != null && order.getTotalAmount().getAmount() != null) {
            paidForProducts = order.getTotalAmount().getAmount();
        } else {
            paidForProducts = BigDecimal.ZERO;
        }
        return paidForProducts.max(BigDecimal.ZERO).setScale(0, RoundingMode.DOWN).intValueExact();
    }
}
