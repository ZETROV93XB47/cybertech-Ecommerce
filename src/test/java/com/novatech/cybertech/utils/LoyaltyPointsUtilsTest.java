package com.novatech.cybertech.utils;

import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.valueObjects.Money;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class LoyaltyPointsUtilsTest {

    @Test
    @DisplayName("1 point per euro paid for the products: subtotal - discount, rounded down, shipping excluded")
    void subtotalMinusDiscountRoundedDown() {
        final OrderEntity order = OrderEntityBuilder.aValidOrderBuilder()
                .subtotalAmount(new BigDecimal("199.98")).discountAmount(new BigDecimal("40.00"))
                .shippingCost(new BigDecimal("15.00")).build();

        assertThat(LoyaltyPointsUtils.pointsFor(order)).isEqualTo(159);
    }

    @Test
    void nullDiscountCountsAsZero() {
        assertThat(LoyaltyPointsUtils.pointsFor(OrderEntityBuilder.aValidOrderBuilder().subtotalAmount(new BigDecimal("49.99")).build()))
                .isEqualTo(49);
    }

    @Test
    void discountAboveSubtotalGivesZero() {
        assertThat(LoyaltyPointsUtils.pointsFor(OrderEntityBuilder.aValidOrderBuilder()
                .subtotalAmount(new BigDecimal("10.00")).discountAmount(new BigDecimal("25.00")).build())).isZero();
    }

    @Test
    @DisplayName("order placed before the price breakdown: falls back to its total")
    void legacyOrderUsesTotal() {
        assertThat(LoyaltyPointsUtils.pointsFor(OrderEntityBuilder.aValidOrderBuilder()
                .totalAmount(new Money(new BigDecimal("120.50"), CurrencyCode.EUR)).build())).isEqualTo(120);
    }

    @Test
    void noAmountAtAllGivesZero() {
        assertThat(LoyaltyPointsUtils.pointsFor(OrderEntityBuilder.aValidOrderBuilder().totalAmount(null).build())).isZero();
    }

    @Test
    @DisplayName("Return: floor of the products refunded, shipping excluded")
    void pointsForReturn_floorOfTheProductsRefunded() {
        assertThat(LoyaltyPointsUtils.pointsForReturn(459, BigDecimal.ZERO, new BigDecimal("45.99"), false)).isEqualTo(45);
    }

    @Test
    @DisplayName("Return: cumulative over the returns of the order, so cents of successive returns are not lost")
    void pointsForReturn_cumulativeOverTheReturnsOfTheOrder() {
        assertThat(LoyaltyPointsUtils.pointsForReturn(459, new BigDecimal("9.87"), new BigDecimal("9.88"), false)).isEqualTo(10);
    }

    @Test
    @DisplayName("Return: never more than the points earned on the order")
    void pointsForReturn_cappedAtThePointsEarned() {
        assertThat(LoyaltyPointsUtils.pointsForReturn(100, new BigDecimal("90.00"), new BigDecimal("50.00"), false)).isEqualTo(10);
        assertThat(LoyaltyPointsUtils.pointsForReturn(100, new BigDecimal("150.00"), new BigDecimal("50.00"), false)).isZero();
    }

    @Test
    @DisplayName("Total return: whatever is left of the points earned")
    void pointsForReturn_totalReturnTakesTheRest() {
        assertThat(LoyaltyPointsUtils.pointsForReturn(459, new BigDecimal("45.00"), new BigDecimal("405.00"), true)).isEqualTo(414);
    }

    @Test
    void pointsForReturn_nullAmountsCountAsZero() {
        assertThat(LoyaltyPointsUtils.pointsForReturn(10, null, null, false)).isZero();
    }
}
