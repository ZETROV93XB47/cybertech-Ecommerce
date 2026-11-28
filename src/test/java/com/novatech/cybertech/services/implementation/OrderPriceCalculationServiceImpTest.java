package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.valueObjects.DiscountTermsSnapshot;
import com.novatech.cybertech.dto.data.DiscountContext;
import com.novatech.cybertech.dto.request.order.OrderItemPriceDto;
import com.novatech.cybertech.dto.request.order.PriceCalculationRequestDto;
import com.novatech.cybertech.dto.response.order.PriceCalculationResultDto;
import com.novatech.cybertech.entities.enums.DiscountCalculationType;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.entities.enums.ShippingType;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import com.novatech.cybertech.exceptions.DiscountTypeNotActiveException;
import com.novatech.cybertech.exceptions.NoStrategyFoundForProcessingTheRequest;
import com.novatech.cybertech.factory.DiscountStrategyFactory;
import com.novatech.cybertech.factory.ShippingProviderStrategyFactory;
import com.novatech.cybertech.services.core.DiscountCampaignService;
import com.novatech.cybertech.services.core.ShippingProviderService;
import com.novatech.cybertech.strategy.discount.DiscountStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static com.novatech.cybertech.constants.CyberTechAppConstants.NO_DISCOUNT_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderPriceCalculationServiceImpTest {

    /** Default shipping cost returned by the mocked ShippingProviderService for DHL+STANDARD. */
    private static final BigDecimal DEFAULT_SHIPPING_COST = new BigDecimal("15.00");

    @Mock private DiscountStrategyFactory discountStrategyFactory;
    @Mock private DiscountCampaignService discountCampaignService;
    @Mock private DiscountStrategy strategy;
    @Mock private ShippingProviderStrategyFactory shippingProviderStrategyFactory;
    @Mock private ShippingProviderService shippingProviderService;

    @InjectMocks
    private OrderPriceCalculationServiceImp service;

    @BeforeEach
    void wireDefaultShippingStub() {
        // Default: DHL+STANDARD resolves and returns a fixed 15.00 shipping cost. Tests that exercise
        // the missing-strategy path or want a different cost override these stubs locally.
        lenient().when(shippingProviderStrategyFactory.getStrategy(any(ShippingProvider.class)))
                .thenReturn(shippingProviderService);
        lenient().when(shippingProviderService.calculateShippingCost(any(ShippingType.class)))
                .thenReturn(DEFAULT_SHIPPING_COST);
    }

    private OrderItemPriceDto item(final String unitPrice, final int quantity) {
        return OrderItemPriceDto.builder()
                .productUuid(UUID.randomUUID())
                .unitPrice(new BigDecimal(unitPrice))
                .quantity(quantity)
                .build();
    }

    private OrderItemPriceDto item(final String unitPrice, final int quantity, final String vatRate) {
        final OrderItemPriceDto item = item(unitPrice, quantity);
        item.setVatRate(new BigDecimal(vatRate));
        return item;
    }

    private static VatBreakdownLine vat(final String rate, final String taxable, final String vatAmount, final String inclTax) {
        return new VatBreakdownLine(new BigDecimal(rate), new BigDecimal(taxable), new BigDecimal(vatAmount), new BigDecimal(inclTax));
    }

    /** Σ amountInclTax of the breakdown = finalAmount = totalExclTax + totalVat. */
    private static void assertVatAddsUp(final PriceCalculationResultDto result) {
        assertThat(result.getVatBreakdown().stream().map(VatBreakdownLine::amountInclTax).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(result.getFinalAmount());
        assertThat(result.getTotalExclTax().add(result.getTotalVat())).isEqualByComparingTo(result.getFinalAmount());
    }

    private PriceCalculationResultDto withStrategyDiscount(final String discount, final DiscountContext terms, final OrderItemPriceDto... items) {
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.PERCENTAGE)).thenReturn(strategy);
        when(strategy.calculateDiscount(any(BigDecimal.class), anyList(), any(DiscountContext.class))).thenReturn(new BigDecimal(discount));
        return service.calculate(request(terms.discountKey(), items), terms);
    }

    private PriceCalculationRequestDto request(final String discountKey, final OrderItemPriceDto... items) {
        return PriceCalculationRequestDto.builder()
                .items(List.of(items))
                .discountKey(discountKey)
                .currencyCode(CurrencyCode.EUR)
                .shippingProvider(ShippingProvider.DHL)
                .shippingType(ShippingType.STANDARD)
                .build();
    }

    private DiscountContext noneContext(final String discountKey) {
        return DiscountContext.builder()
                .discountKey(discountKey)
                .calculationType(DiscountCalculationType.NONE)
                .build();
    }

    private DiscountContext percentageContext(final String discountKey, final BigDecimal percentage) {
        return DiscountContext.builder()
                .discountKey(discountKey)
                .calculationType(DiscountCalculationType.PERCENTAGE)
                .percentage(percentage)
                .build();
    }

    @Test
    @DisplayName("NO_DISCOUNT short-circuits: campaign service NOT consulted, factory NOT consulted; shipping cost folded into final")
    void noneSkipsStrategy() {
        final PriceCalculationResultDto result = service.calculate(
                request(NO_DISCOUNT_KEY, item("10.00", 2), item("5.00", 3)));

        assertThat(result.getBaseAmount()).isEqualByComparingTo("35.00");
        assertThat(result.getDiscountAmount()).isEqualByComparingTo("0.00");
        assertThat(result.getShippingCost()).isEqualByComparingTo(DEFAULT_SHIPPING_COST);
        // base 35 + shipping 15 = 50
        assertThat(result.getFinalAmount()).isEqualByComparingTo("50.00");
        assertThat(result.getDiscountKey()).isEqualTo(NO_DISCOUNT_KEY);
        assertThat(result.getCurrencyCode()).isEqualTo(CurrencyCode.EUR);
        verify(discountCampaignService, never()).getActiveDiscountContext(any());
        verify(discountStrategyFactory, never()).getStrategy(any());
    }

    @Test
    @DisplayName("PERCENTAGE: factory resolved by calc type, items + context forwarded to strategy")
    void percentageDelegatesToStrategy() {
        final DiscountContext ctx = percentageContext("BLACK_FRIDAY", new BigDecimal("40"));
        when(discountCampaignService.getActiveDiscountContext("BLACK_FRIDAY")).thenReturn(ctx);
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.PERCENTAGE)).thenReturn(strategy);
        when(strategy.calculateDiscount(any(BigDecimal.class), anyList(), any(DiscountContext.class)))
                .thenReturn(new BigDecimal("40.00"));

        final PriceCalculationResultDto result = service.calculate(
                request("BLACK_FRIDAY", item("50.00", 2)));

        assertThat(result.getBaseAmount()).isEqualByComparingTo("100.00");
        assertThat(result.getDiscountAmount()).isEqualByComparingTo("40.00");
        // base 100 - discount 40 + shipping 15 = 75
        assertThat(result.getFinalAmount()).isEqualByComparingTo("75.00");
        verify(strategy).calculateDiscount(any(BigDecimal.class), anyList(), any(DiscountContext.class));
    }

    @Test
    @DisplayName("discount > base clamps discounted subtotal at 0, but shipping is still added on top")
    void finalAmountClampedToZero() {
        final DiscountContext ctx = percentageContext("BLACK_FRIDAY", new BigDecimal("40"));
        when(discountCampaignService.getActiveDiscountContext("BLACK_FRIDAY")).thenReturn(ctx);
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.PERCENTAGE)).thenReturn(strategy);
        when(strategy.calculateDiscount(any(BigDecimal.class), anyList(), any(DiscountContext.class)))
                .thenReturn(new BigDecimal("20.00"));

        final PriceCalculationResultDto result = service.calculate(
                request("BLACK_FRIDAY", item("10.00", 1)));

        // max(10 - 20, 0) + 15 = 0 + 15 = 15
        assertThat(result.getFinalAmount()).isEqualByComparingTo("15.00");
    }

    @Test
    @DisplayName("DiscountCampaignService throws (disabled / out of window) propagates without invoking strategy")
    void inactiveCampaignPropagates() {
        when(discountCampaignService.getActiveDiscountContext("BLACK_FRIDAY"))
                .thenThrow(new DiscountTypeNotActiveException("Discount BLACK_FRIDAY is disabled"));

        assertThatThrownBy(() -> service.calculate(request("BLACK_FRIDAY", item("10.00", 1))))
                .isInstanceOf(DiscountTypeNotActiveException.class)
                .hasMessageContaining("BLACK_FRIDAY");

        verify(discountStrategyFactory, never()).getStrategy(any());
    }

    @Test
    @DisplayName("Active context but no strategy wired for calc type throws DiscountTypeNotActiveException")
    void missingStrategyThrows() {
        final DiscountContext ctx = percentageContext("WINTER_SALES", new BigDecimal("15"));
        when(discountCampaignService.getActiveDiscountContext("WINTER_SALES")).thenReturn(ctx);
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.PERCENTAGE)).thenReturn(null);

        assertThatThrownBy(() -> service.calculate(request("WINTER_SALES", item("10.00", 1))))
                .isInstanceOf(DiscountTypeNotActiveException.class)
                .hasMessageContaining("No DiscountStrategy wired");
    }

    @Test
    @DisplayName("baseAmount < minOrderAmount: discount = 0, strategy not called")
    void belowMinOrderSkipsDiscount() {
        final DiscountContext ctx = DiscountContext.builder()
                .discountKey("BLACK_FRIDAY")
                .calculationType(DiscountCalculationType.PERCENTAGE)
                .percentage(new BigDecimal("40"))
                .minOrderAmount(new BigDecimal("100.00"))
                .build();
        when(discountCampaignService.getActiveDiscountContext("BLACK_FRIDAY")).thenReturn(ctx);

        final PriceCalculationResultDto result = service.calculate(
                request("BLACK_FRIDAY", item("10.00", 1))); // base = 10, below min 100

        assertThat(result.getBaseAmount()).isEqualByComparingTo("10.00");
        assertThat(result.getDiscountAmount()).isEqualByComparingTo("0.00");
        // base 10 + shipping 15 = 25 (no discount applied because below min)
        assertThat(result.getFinalAmount()).isEqualByComparingTo("25.00");
        verify(discountStrategyFactory, never()).getStrategy(any());
    }

    @Test
    @DisplayName("baseAmount >= minOrderAmount: discount applies normally")
    void atMinOrderAppliesDiscount() {
        final DiscountContext ctx = DiscountContext.builder()
                .discountKey("BLACK_FRIDAY")
                .calculationType(DiscountCalculationType.PERCENTAGE)
                .percentage(new BigDecimal("40"))
                .minOrderAmount(new BigDecimal("100.00"))
                .build();
        when(discountCampaignService.getActiveDiscountContext("BLACK_FRIDAY")).thenReturn(ctx);
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.PERCENTAGE)).thenReturn(strategy);
        when(strategy.calculateDiscount(any(BigDecimal.class), anyList(), any(DiscountContext.class)))
                .thenReturn(new BigDecimal("40.00"));

        final PriceCalculationResultDto result = service.calculate(
                request("BLACK_FRIDAY", item("100.00", 1))); // base = 100, equals min

        assertThat(result.getDiscountAmount()).isEqualByComparingTo("40.00");
    }

    @Test
    @DisplayName("baseAmount rounded HALF_UP to 2 dp")
    void baseAmountScaleIsTwo() {
        final PriceCalculationResultDto result = service.calculate(
                request(NO_DISCOUNT_KEY, item("3.333", 3)));

        assertThat(result.getBaseAmount().scale()).isEqualTo(2);
        // base 9.999 → rounded to 10.00 (NO_DISCOUNT path uses .setScale(HALF_UP)) + shipping 15 = 25.00
        assertThat(result.getFinalAmount()).isEqualByComparingTo("25.00");
    }

    @Test
    @DisplayName("currency from request is preserved on result and asFinalMoney()")
    void currencyIsPreserved() {
        final PriceCalculationResultDto result = service.calculate(
                PriceCalculationRequestDto.builder()
                        .items(List.of(item("10.00", 1)))
                        .discountKey(NO_DISCOUNT_KEY)
                        .currencyCode(CurrencyCode.USD)
                        .shippingProvider(ShippingProvider.DHL)
                        .shippingType(ShippingType.STANDARD)
                        .build());

        assertThat(result.getCurrencyCode()).isEqualTo(CurrencyCode.USD);
        assertThat(result.asFinalMoney().getCurrencyCode()).isEqualTo(CurrencyCode.USD);
        // base 10 + shipping 15 = 25
        assertThat(result.asFinalMoney().getAmount()).isEqualByComparingTo("25.00");
    }

    // -----------------------------------------------------------------
    // Shipping integration tests
    // -----------------------------------------------------------------

    @Test
    @DisplayName("shipping cost is added to finalAmount and surfaced via getShippingCost()")
    void shippingCostAddedToFinalAmount() {
        // Override the default 15.00 stub with an explicit 7.50 to make the assertion crisp.
        when(shippingProviderService.calculateShippingCost(ShippingType.EXPRESS))
                .thenReturn(new BigDecimal("7.50"));

        final PriceCalculationResultDto result = service.calculate(
                PriceCalculationRequestDto.builder()
                        .items(List.of(item("20.00", 1)))
                        .discountKey(NO_DISCOUNT_KEY)
                        .currencyCode(CurrencyCode.EUR)
                        .shippingProvider(ShippingProvider.FEDEX)
                        .shippingType(ShippingType.EXPRESS)
                        .build());

        assertThat(result.getBaseAmount()).isEqualByComparingTo("20.00");
        assertThat(result.getShippingCost()).isEqualByComparingTo("7.50");
        // base 20 + shipping 7.50 = 27.50
        assertThat(result.getFinalAmount()).isEqualByComparingTo("27.50");
        verify(shippingProviderStrategyFactory).getStrategy(ShippingProvider.FEDEX);
        verify(shippingProviderService).calculateShippingCost(ShippingType.EXPRESS);
    }

    @Test
    @DisplayName("missing ShippingProviderService for the requested provider throws NoStrategyFoundForProcessingTheRequest")
    void noShippingStrategyThrowsNoStrategyFoundForProcessingTheRequest() {
        when(shippingProviderStrategyFactory.getStrategy(ShippingProvider.DHL)).thenReturn(null);

        assertThatThrownBy(() -> service.calculate(
                request(NO_DISCOUNT_KEY, item("10.00", 1))))
                .isInstanceOf(NoStrategyFoundForProcessingTheRequest.class)
                .hasMessageContaining("DHL");
    }

    @Test
    @DisplayName("NO_DISCOUNT path: shipping is added exactly once to finalAmount (no double-counting)")
    void shippingCostNotDoubleCountedOnNO_DISCOUNT() {
        final PriceCalculationResultDto result = service.calculate(
                request(NO_DISCOUNT_KEY, item("100.00", 1)));

        assertThat(result.getBaseAmount()).isEqualByComparingTo("100.00");
        assertThat(result.getShippingCost()).isEqualByComparingTo(DEFAULT_SHIPPING_COST);
        // base + shipping (NOT base + shipping + shipping); the NO_DISCOUNT branch must add shipping
        // exactly once just like the discounted branch.
        assertThat(result.getFinalAmount()).isEqualByComparingTo("115.00");
        verify(shippingProviderStrategyFactory).getStrategy(ShippingProvider.DHL);
        verify(shippingProviderService).calculateShippingCost(ShippingType.STANDARD);
    }

    @Test
    @DisplayName("explicit discount terms (re-pricing an order): applied as-is, the campaign is never looked up")
    void explicitTerms_campaignNotConsulted() {
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.PERCENTAGE)).thenReturn(strategy);
        when(strategy.calculateDiscount(any(BigDecimal.class), anyList(), any(DiscountContext.class)))
                .thenReturn(new BigDecimal("20.00"));
        final DiscountContext frozen = percentageContext("BLACK_FRIDAY", new BigDecimal("20"));

        final PriceCalculationResultDto result = service.calculate(request("BLACK_FRIDAY", item("100.00", 1)), frozen);

        assertThat(result.getDiscountAmount()).isEqualByComparingTo("20.00");
        assertThat(result.getFinalAmount()).isEqualByComparingTo("95.00");
        assertThat(result.getAppliedDiscount()).isEqualTo(frozen);
        verify(discountCampaignService, never()).getActiveDiscountContext(any());
    }

    @Test
    @DisplayName("no terms snapshot + campaign no longer active: falls back to no discount instead of failing")
    void noSnapshot_inactiveCampaign_fallsBackToNoDiscount() {
        when(discountCampaignService.getActiveDiscountContext("BLACK_FRIDAY"))
                .thenThrow(new DiscountTypeNotActiveException("expired"));

        final PriceCalculationResultDto result = service.calculate(request("BLACK_FRIDAY", item("100.00", 1)), null);

        assertThat(result.getDiscountAmount()).isEqualByComparingTo("0.00");
        assertThat(result.getFinalAmount()).isEqualByComparingTo("115.00");
        assertThat(result.getAppliedDiscount().calculationType()).isEqualTo(DiscountCalculationType.NONE);
        verify(discountStrategyFactory, never()).getStrategy(any());
    }

    @Test
    @DisplayName("loyalty reward with free shipping: shipping fee 0 whatever the provider, discount still applied")
    void freeShippingTermsZeroTheFee() {
        final DiscountContext reward = DiscountContext.builder().discountKey("LOYALTY_PLATINUM")
                .calculationType(DiscountCalculationType.PERCENTAGE).percentage(new BigDecimal("8")).freeShipping(true).build();
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.PERCENTAGE)).thenReturn(strategy);
        when(strategy.calculateDiscount(any(BigDecimal.class), anyList(), any(DiscountContext.class))).thenReturn(new BigDecimal("8.00"));

        final PriceCalculationResultDto result = service.calculate(request("LOYALTY_PLATINUM", item("100.00", 1)), reward);

        assertThat(result.getShippingCost()).isEqualByComparingTo("0.00");
        assertThat(result.getFinalAmount()).isEqualByComparingTo("92.00");
        assertThat(result.getDiscountKey()).isEqualTo("LOYALTY_PLATINUM");
        verify(shippingProviderService, never()).calculateShippingCost(any());
    }

    @Test
    @DisplayName("free shipping survives the order snapshot, so a modification keeps it")
    void freeShippingKeptBySnapshot() {
        final DiscountContext reward = DiscountContext.builder().discountKey("LOYALTY_DIAMOND")
                .calculationType(DiscountCalculationType.PERCENTAGE).percentage(new BigDecimal("10")).freeShipping(true).build();

        final DiscountContext reloaded = DiscountTermsSnapshot.from(reward).toDiscountContext("LOYALTY_DIAMOND");

        assertThat(reloaded.grantsFreeShipping()).isTrue();
        assertThat(DiscountTermsSnapshot.from(percentageContext("BLACK_FRIDAY", BigDecimal.TEN))
                .toDiscountContext("BLACK_FRIDAY").grantsFreeShipping()).isFalse();
    }

    // ----------------------------------------------------------------------
    // VAT of the amount paid
    // ----------------------------------------------------------------------

    @Test
    @DisplayName("VAT: no discount, one rate (default when the line has none), shipping in the group")
    void vatSingleRate() {
        final PriceCalculationResultDto result = service.calculate(request(NO_DISCOUNT_KEY, item("10.00", 2), item("5.00", 3)));

        // 35.00 + 15.00 shipping = 50.00 at 20 %: 41.67 + 8.33
        assertThat(result.getVatBreakdown()).containsExactly(vat("20.00", "41.67", "8.33", "50.00"));
        assertThat(result.getTotalExclTax()).isEqualByComparingTo("41.67");
        assertThat(result.getTotalVat()).isEqualByComparingTo("8.33");
        assertVatAddsUp(result);
    }

    @Test
    @DisplayName("VAT: the discount lowers the taxable base, allocated pro rata to the rates; shipping at the main rate")
    void vatAfterDiscountTwoRates() {
        final PriceCalculationResultDto result = withStrategyDiscount("10.00", percentageContext("BLACK_FRIDAY", BigDecimal.TEN),
                item("100.00", 1, "20.00"), item("50.00", 1, "5.50"));

        // 150 - 10 + 15 = 155. 5.5 %: 50 - round(10 * 50 / 150) = 46.67; 20 %: 100 - 6.67 + 15 = 108.33.
        assertThat(result.getFinalAmount()).isEqualByComparingTo("155.00");
        assertThat(result.getVatBreakdown()).containsExactly(
                vat("20.00", "90.28", "18.05", "108.33"),
                vat("5.50", "44.24", "2.43", "46.67"));
        assertThat(result.getTotalExclTax()).isEqualByComparingTo("134.52");
        assertThat(result.getTotalVat()).isEqualByComparingTo("20.48");
        assertVatAddsUp(result);
    }

    @Test
    @DisplayName("VAT: discount above the subtotal (clamped) leaves only the shipping fee taxed")
    void vatOnlyShippingWhenFullyDiscounted() {
        final PriceCalculationResultDto result = withStrategyDiscount("200.00", percentageContext("BLACK_FRIDAY", new BigDecimal("100")),
                item("100.00", 1, "20.00"), item("50.00", 1, "5.50"));

        assertThat(result.getFinalAmount()).isEqualByComparingTo("15.00");
        assertThat(result.getVatBreakdown()).containsExactly(vat("20.00", "12.50", "2.50", "15.00"));
        assertVatAddsUp(result);
    }

    @Test
    @DisplayName("VAT: loyalty reward with free shipping: only the discounted products are taxed")
    void vatWithFreeShippingReward() {
        final DiscountContext reward = DiscountContext.builder().discountKey("LOYALTY_PLATINUM")
                .calculationType(DiscountCalculationType.PERCENTAGE).percentage(new BigDecimal("8")).freeShipping(true).build();

        final PriceCalculationResultDto result = withStrategyDiscount("8.00", reward, item("100.00", 1, "20.00"));

        assertThat(result.getFinalAmount()).isEqualByComparingTo("92.00");
        assertThat(result.getVatBreakdown()).containsExactly(vat("20.00", "76.67", "15.33", "92.00"));
        assertVatAddsUp(result);
    }

    @Test
    @DisplayName("VAT: 100 % discount and free shipping: nothing paid, empty breakdown, zero totals")
    void vatNothingPaid() {
        final DiscountContext reward = DiscountContext.builder().discountKey("LOYALTY_DIAMOND")
                .calculationType(DiscountCalculationType.PERCENTAGE).percentage(new BigDecimal("100")).freeShipping(true).build();

        final PriceCalculationResultDto result = withStrategyDiscount("100.00", reward, item("100.00", 1, "20.00"));

        assertThat(result.getFinalAmount()).isEqualByComparingTo("0.00");
        assertThat(result.getVatBreakdown()).isEmpty();
        assertThat(result.getTotalExclTax()).isEqualByComparingTo("0.00");
        assertThat(result.getTotalVat()).isEqualByComparingTo("0.00");
    }
}
