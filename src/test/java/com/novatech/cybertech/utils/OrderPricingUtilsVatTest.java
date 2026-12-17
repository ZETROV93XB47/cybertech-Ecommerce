package com.novatech.cybertech.utils;

import com.novatech.cybertech.dto.request.order.OrderItemPriceDto;
import com.novatech.cybertech.dto.request.order.PriceCalculationRequestDto;
import com.novatech.cybertech.dto.response.order.PriceCalculationResultDto;
import com.novatech.cybertech.entities.CartItemEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.OrderItemEntity;
import com.novatech.cybertech.entities.ProductEntity;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.entities.enums.ShippingType;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import com.novatech.cybertech.fixtures.builders.CartItemEntityBuilder;
import com.novatech.cybertech.fixtures.builders.OrderItemEntityBuilder;
import com.novatech.cybertech.fixtures.builders.ProductEntityBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.novatech.cybertech.constants.CyberTechAppConstants.NO_DISCOUNT_KEY;
import static org.assertj.core.api.Assertions.assertThat;

/** VAT helpers of {@link OrderPricingUtils}: rates of a cart / a modified order, VAT copied onto the order. */
class OrderPricingUtilsVatTest {

    private static final String BOOK = "BOOK";
    private static final BigDecimal FROZEN_RATE = new BigDecimal("20.00");
    private static final BigDecimal CURRENT_RATE = new BigDecimal("5.50");
    private static final Map<String, BigDecimal> CURRENT_RATES = Map.of(BOOK, CURRENT_RATE);
    private static final int ORDERED_QUANTITY = 2;

    private static ProductEntity book() {
        return ProductEntityBuilder.aValidProductBuilder().category(BOOK).price(new BigDecimal("30.00")).build();
    }

    private static OrderItemEntity orderedLine(final ProductEntity product, final BigDecimal vatRate) {
        return OrderItemEntityBuilder.aValidOrderItemBuilder()
                .productEntity(product).quantity(ORDERED_QUANTITY).unitPrice(new BigDecimal("25.00")).vatRate(vatRate).build();
    }

    @ParameterizedTest(name = "ordered 2 at 20 %, now {0} -> {1} %")
    @CsvSource({
            "1, 20.00",   // lower quantity: keeps its price, so its frozen rate
            "2, 20.00",   // same quantity: idem
            "3, 5.50"     // higher quantity: repriced, so the category's current rate
    })
    @DisplayName("an ordered line keeps its frozen rate exactly when it keeps its price")
    void orderedLine(final int newQuantity, final String expected) {
        final ProductEntity product = book();

        final Map<UUID, BigDecimal> rates = OrderPricingUtils.vatRatesForUpdate(
                List.of(orderedLine(product, FROZEN_RATE)), List.of(product), Map.of(product.getUuid(), newQuantity), CURRENT_RATES);

        assertThat(rates.get(product.getUuid())).isEqualByComparingTo(expected);
    }

    @Test
    @DisplayName("a product added to the order, or a legacy line without a rate, takes the current rate")
    void newProductAndLegacyLine() {
        final ProductEntity legacy = book();
        final ProductEntity added = book();

        final Map<UUID, BigDecimal> rates = OrderPricingUtils.vatRatesForUpdate(
                List.of(orderedLine(legacy, null)), List.of(legacy, added),
                Map.of(legacy.getUuid(), 1, added.getUuid(), 1), CURRENT_RATES);

        assertThat(rates.get(legacy.getUuid())).isEqualByComparingTo(CURRENT_RATE);
        assertThat(rates.get(added.getUuid())).isEqualByComparingTo(CURRENT_RATE);
    }

    @Test
    @DisplayName("a category without a rate (or a product without category) is at the default 20 %")
    void defaultRate() {
        final ProductEntity unknown = ProductEntityBuilder.aValidProductBuilder().category("UNKNOWN").build();
        final ProductEntity noCategory = ProductEntityBuilder.aValidProductBuilder().category(null).build();

        assertThat(OrderPricingUtils.vatRateOf(CURRENT_RATES, unknown)).isEqualByComparingTo("20.00");
        assertThat(OrderPricingUtils.vatRateOf(CURRENT_RATES, noCategory)).isEqualByComparingTo("20.00");
        assertThat(OrderPricingUtils.vatRateOf(CURRENT_RATES, book())).isEqualByComparingTo(CURRENT_RATE);
    }

    @Test
    @DisplayName("cartPriceRequest prices each line at its category's current rate")
    void cartPriceRequestCarriesRates() {
        final ProductEntity book = book();
        final ProductEntity computer = ProductEntityBuilder.aValidProductBuilder().category("COMPUTER").build();
        final List<CartItemEntity> cart = List.of(
                CartItemEntityBuilder.aValidCartItemBuilder().productEntity(book).quantity(1).build(),
                CartItemEntityBuilder.aValidCartItemBuilder().productEntity(computer).quantity(1).build());

        final PriceCalculationRequestDto request = OrderPricingUtils.cartPriceRequest(cart, CURRENT_RATES, NO_DISCOUNT_KEY,
                ShippingProvider.DHL, ShippingType.STANDARD);

        assertThat(request.getItems()).extracting(OrderItemPriceDto::getVatRate)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(CURRENT_RATE, new BigDecimal("20.00"));
    }

    @Test
    @DisplayName("applyPriceBreakdown copies the VAT onto the order (a copy of the breakdown, not the result's list)")
    void applyPriceBreakdownCopiesVat() {
        final List<VatBreakdownLine> breakdown = List.of(new VatBreakdownLine(FROZEN_RATE, new BigDecimal("80.00"),
                new BigDecimal("16.00"), new BigDecimal("96.00")));
        final OrderEntity order = OrderEntity.builder().vatBreakdown(new ArrayList<>()).build();

        OrderPricingUtils.applyPriceBreakdown(order, PriceCalculationResultDto.builder()
                .baseAmount(new BigDecimal("80.00")).discountAmount(BigDecimal.ZERO).shippingCost(new BigDecimal("16.00"))
                .finalAmount(new BigDecimal("96.00")).currencyCode(CurrencyCode.EUR)
                .totalExclTax(new BigDecimal("80.00")).totalVat(new BigDecimal("16.00")).vatBreakdown(breakdown)
                .build());

        assertThat(order.getTotalExclTax()).isEqualByComparingTo("80.00");
        assertThat(order.getTotalVat()).isEqualByComparingTo("16.00");
        assertThat(order.getVatBreakdown()).isEqualTo(breakdown).isNotSameAs(breakdown);
    }

    @Test
    @DisplayName("applyPriceBreakdown without VAT (result built without it) leaves no breakdown")
    void applyPriceBreakdownWithoutVat() {
        final OrderEntity order = OrderEntity.builder().build();

        OrderPricingUtils.applyPriceBreakdown(order, PriceCalculationResultDto.builder()
                .finalAmount(new BigDecimal("10.00")).currencyCode(CurrencyCode.EUR).build());

        assertThat(order.getVatBreakdown()).isNull();
        assertThat(order.getTotalVat()).isNull();
    }
}
