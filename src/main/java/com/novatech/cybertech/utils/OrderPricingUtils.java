package com.novatech.cybertech.utils;

import com.novatech.cybertech.dto.data.LoyaltyReward;
import com.novatech.cybertech.services.core.OrderPriceCalculationService;
import com.novatech.cybertech.dto.request.order.OrderItemPriceDto;
import com.novatech.cybertech.dto.request.order.PriceCalculationRequestDto;
import com.novatech.cybertech.dto.response.order.PriceCalculationResultDto;
import com.novatech.cybertech.entities.CartEntity;
import com.novatech.cybertech.entities.CartItemEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.OrderItemEntity;
import com.novatech.cybertech.entities.ProductEntity;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.entities.enums.ShippingType;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.exceptions.CartIsEmptyException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.novatech.cybertech.constants.CyberTechAppConstants.DEFAULT_VAT_RATE;

/**
 * Order pricing helpers shared by order creation, {@code updateOrder} and the order quote, so a
 * quote is priced exactly like the order placed right after it, and the persisted breakdown
 * (subtotal, discount, shipping, total) can never drift from the stored total.
 */
public final class OrderPricingUtils {

    /** Every order is priced in EUR today. */
    public static final CurrencyCode ORDER_CURRENCY = CurrencyCode.EUR;

    private OrderPricingUtils() {
    }

    /**
     * The lines of the cart an order (or a quote) is built from.
     *
     * @param cart         the caller's cart; may be {@code null} (no cart yet).
     * @param errorMessage message of the exception when there is nothing to order.
     * @return the cart items, never empty.
     * @throws CartIsEmptyException (409 CART_IS_EMPTY) when the cart is missing or empty.
     */
    public static List<CartItemEntity> requireCartItems(final CartEntity cart, final String errorMessage) {
        if (cart == null || cart.getCartItems() == null || cart.getCartItems().isEmpty()) {
            throw new CartIsEmptyException(errorMessage);
        }
        return cart.getCartItems();
    }

    /**
     * Price request for the given cart lines at the products' CURRENT prices and VAT rates — the
     * cart itself carries no frozen price (see {@code CartItemEntity}).
     *
     * @param vatRates current VAT rate per category key ({@code VatRateService#currentRates}).
     */
    public static PriceCalculationRequestDto cartPriceRequest(final List<CartItemEntity> cartItems, final Map<String, BigDecimal> vatRates,
                                                              final String discountKey,
                                                              final ShippingProvider shippingProvider, final ShippingType shippingType) {
        final List<OrderItemPriceDto> items = cartItems.stream()
                .map(item -> OrderItemPriceDto.builder()
                        .productUuid(item.getProductEntity().getUuid())
                        .unitPrice(item.getProductEntity().getPrice())
                        .quantity(item.getQuantity())
                        .vatRate(vatRateOf(vatRates, item.getProductEntity()))
                        .build())
                .toList();
        return PriceCalculationRequestDto.builder()
                .items(items)
                .discountKey(discountKey)
                .currencyCode(ORDER_CURRENCY)
                .shippingProvider(shippingProvider)
                .shippingType(shippingType)
                .build();
    }

    /**
     * Unit price of each line of a modified order ({@code updateOrder}), per product:
     * <ul>
     *   <li>already ordered, quantity unchanged or lower: the price of the order line
     *       ({@link OrderItemEntity#getUnitPrice()}), so a price change in the catalogue since
     *       the order never moves its total (no complement, no refund for an address change);</li>
     *   <li>already ordered, quantity higher: the current price, for the whole line;</li>
     *   <li>not in the order yet (or a line without a stored price): the current price.</li>
     * </ul>
     *
     * @param orderedLines  the order lines BEFORE the modification.
     * @param products      the products of the modified order.
     * @param newQuantities the requested quantity per product UUID.
     * @return the unit price to charge, per product UUID.
     */
    public static Map<UUID, BigDecimal> unitPricesForUpdate(final Collection<OrderItemEntity> orderedLines,
                                                            final List<ProductEntity> products,
                                                            final Map<UUID, Integer> newQuantities) {
        final Map<UUID, OrderItemEntity> orderedByProduct = orderedByProduct(orderedLines);
        return products.stream().collect(Collectors.toMap(ProductEntity::getUuid, product -> {
            final OrderItemEntity ordered = orderedByProduct.get(product.getUuid());
            return keepsOrderedPrice(ordered, newQuantities.get(product.getUuid()))
                    ? ordered.getUnitPrice() : Objects.requireNonNull(product.getPrice());
        }));
    }

    /**
     * VAT rate of each line of a modified order ({@code updateOrder}), per product — the same rule
     * as {@link #unitPricesForUpdate}: a line that keeps its ordered price keeps the rate frozen on
     * it; a repriced or new line (or a line without a stored rate) takes its category's current rate.
     *
     * @param currentRates current VAT rate per category key ({@code VatRateService#currentRates}).
     * @return the VAT rate (percent) per product UUID, never null.
     */
    public static Map<UUID, BigDecimal> vatRatesForUpdate(final Collection<OrderItemEntity> orderedLines,
                                                          final List<ProductEntity> products,
                                                          final Map<UUID, Integer> newQuantities,
                                                          final Map<String, BigDecimal> currentRates) {
        final Map<UUID, OrderItemEntity> orderedByProduct = orderedByProduct(orderedLines);
        return products.stream().collect(Collectors.toMap(ProductEntity::getUuid, product -> {
            final OrderItemEntity ordered = orderedByProduct.get(product.getUuid());
            return keepsOrderedPrice(ordered, newQuantities.get(product.getUuid())) && ordered.getVatRate() != null
                    ? ordered.getVatRate() : vatRateOf(currentRates, product);
        }));
    }

    /** Current VAT rate of {@code product}'s category; {@link com.novatech.cybertech.constants.CyberTechAppConstants#DEFAULT_VAT_RATE} when it has none. */
    public static BigDecimal vatRateOf(final Map<String, BigDecimal> vatRates, final ProductEntity product) {
        final BigDecimal rate = product.getCategory() == null ? null : vatRates.get(product.getCategory());
        return rate != null ? rate : DEFAULT_VAT_RATE;
    }

    private static Map<UUID, OrderItemEntity> orderedByProduct(final Collection<OrderItemEntity> orderedLines) {
        return orderedLines.stream()
                .filter(line -> line.getProductEntity() != null)
                .collect(Collectors.toMap(line -> line.getProductEntity().getUuid(), Function.identity(), (first, second) -> first));
    }

    /** Quantity unchanged or lower on a line with a stored price: the line keeps what it was ordered at. */
    private static boolean keepsOrderedPrice(final OrderItemEntity ordered, final Integer newQuantity) {
        return ordered != null
                && ordered.getUnitPrice() != null
                && ordered.getQuantity() != null
                && newQuantity != null
                && newQuantity <= ordered.getQuantity();
    }

    /**
     * Copy the price breakdown and its VAT onto the order. Leaves {@code discountKey} and the
     * discount terms snapshot untouched: they are set once, when the order is placed.
     *
     * @param order  the order to update.
     * @param result the price computed for the order's current lines and shipping options.
     */
    public static void applyPriceBreakdown(final OrderEntity order, final PriceCalculationResultDto result) {
        order.setTotalAmount(result.asFinalMoney());
        order.setSubtotalAmount(result.getBaseAmount());
        order.setDiscountAmount(result.getDiscountAmount());
        order.setShippingCost(result.getShippingCost());
        order.setTotalExclTax(result.getTotalExclTax());
        order.setTotalVat(result.getTotalVat());
        order.setVatBreakdown(result.getVatBreakdown() == null ? null : new ArrayList<>(result.getVatBreakdown()));
    }

    /**
     * Sets the order's indicative delivery dates from the delivery window of the shipping option it
     * was just priced with, counted from its {@code orderDate}. Left untouched when either is missing.
     */
    public static void applyDeliveryEstimate(final OrderEntity order, final PriceCalculationResultDto result) {
        if (result.getDeliveryWindow() == null || order.getOrderDate() == null) {
            return;
        }
        final DeliveryEstimateUtils.DeliveryEstimate estimate =
                DeliveryEstimateUtils.estimate(result.getDeliveryWindow(), order.getOrderDate());
        order.setEstimatedDeliveryFrom(estimate.from());
        order.setEstimatedDeliveryTo(estimate.to());
    }

    /**
     * Price a cart request with a loyalty reward's terms when one is used, else with the current
     * terms of the request's campaign — the same call for the quote and the order.
     *
     * @param reward the reward from {@code LoyaltyService#resolveReward}, or {@code null}.
     */
    public static PriceCalculationResultDto priceCart(final OrderPriceCalculationService priceService,
                                                      final PriceCalculationRequestDto request, final LoyaltyReward reward) {
        return reward == null ? priceService.calculate(request) : priceService.calculate(request, reward.terms());
    }

    /** discountKey to price with: the reward's ({@code LOYALTY_<tierKey>}) when one is used, else {@code discountKey}. */
    public static String effectiveDiscountKey(final LoyaltyReward reward, final String discountKey) {
        return reward == null ? discountKey : reward.terms().discountKey();
    }
}
