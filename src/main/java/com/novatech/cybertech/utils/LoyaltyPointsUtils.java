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
        return floorPoints(paidForProducts);
    }

    /**
     * Points to take back for an accepted return, mirroring the earn rule (1 point per euro paid
     * for the products, rounded down) on the products part of the refunds, cumulated over the
     * order's returns so that successive partial returns never take back more than one floor of
     * their sum: {@code min(earned, floor(before + refunded)) - min(earned, floor(before))}. A total
     * return takes back whatever is left of {@code earnedPoints}.
     *
     * @param earnedPoints             points the order earned at delivery
     * @param productsRefundedBefore   products part of the order's returns accepted before this one
     * @param productsRefunded         products part of this return's refund (shipping excluded)
     * @param totalReturn              this return completes the return of the whole order
     * @return the points due, never negative
     */
    public static int pointsForReturn(final int earnedPoints, final BigDecimal productsRefundedBefore,
                                      final BigDecimal productsRefunded, final boolean totalReturn) {
        final BigDecimal before = productsRefundedBefore == null ? BigDecimal.ZERO : productsRefundedBefore;
        final BigDecimal now = productsRefunded == null ? BigDecimal.ZERO : productsRefunded;
        final int alreadyDue = Math.min(earnedPoints, floorPoints(before));
        final int dueAfter = totalReturn ? earnedPoints : Math.min(earnedPoints, floorPoints(before.add(now)));
        return Math.max(0, dueAfter - alreadyDue);
    }

    private static int floorPoints(final BigDecimal amount) {
        return amount.max(BigDecimal.ZERO).setScale(0, RoundingMode.DOWN).intValueExact();
    }
}
