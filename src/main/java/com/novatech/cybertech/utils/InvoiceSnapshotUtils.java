package com.novatech.cybertech.utils;

import com.novatech.cybertech.config.InvoiceProperties;
import com.novatech.cybertech.dto.data.ReturnRefund;
import com.novatech.cybertech.dto.request.order.OrderItemPriceDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.OrderItemEntity;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.entities.valueObjects.Address;
import com.novatech.cybertech.entities.valueObjects.InvoiceBuyer;
import com.novatech.cybertech.entities.valueObjects.InvoiceLine;
import com.novatech.cybertech.entities.valueObjects.InvoiceSeller;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Builds what an invoice copies from its order (pure functions, no I/O). Amounts come from the
 * order's frozen columns; only the per-line amounts excluding VAT are derived here, with the
 * rounding of {@link VatCalculationUtils}.
 */
public final class InvoiceSnapshotUtils {

    private static final String SHIPPING_DESIGNATION = "Livraison %s %s";
    private static final String LOYALTY_DISCOUNT_LABEL = "Récompense fidélité %s";
    private static final String UNKNOWN_BUYER = "Client";
    private static final String NAME_SEPARATOR = " ";

    /** Largest gross amount first, highest rate on a tie: the first rate is the order's main one. */
    private static final Comparator<Map.Entry<BigDecimal, BigDecimal>> MAIN_RATE_FIRST =
            Map.Entry.<BigDecimal, BigDecimal>comparingByValue().thenComparing(Map.Entry.comparingByKey()).reversed();

    private InvoiceSnapshotUtils() {
    }

    /** Copy of the configured seller identity. */
    public static InvoiceSeller sellerOf(final InvoiceProperties.Seller seller) {
        return new InvoiceSeller(seller.getName(), seller.getLegalForm(), seller.getStreet(), seller.getZipCode(),
                seller.getCity(), seller.getCountry(), seller.getSiren(), seller.getRcs(), seller.getVatNumber(),
                seller.getEmail());
    }

    /** Account name and delivery address of the order. */
    public static InvoiceBuyer buyerOf(final OrderEntity order) {
        final UserEntity user = order.getUserEntity();
        final String name = user == null ? UNKNOWN_BUYER
                : Stream.of(user.getFirstName(), user.getLastName())
                .filter(part -> part != null && !part.isBlank())
                .collect(Collectors.joining(NAME_SEPARATOR));
        final Optional<Address> address = Optional.ofNullable(order.getShippingAddress());
        return new InvoiceBuyer(name.isBlank() ? UNKNOWN_BUYER : name,
                address.map(Address::getStreet).orElse(null),
                address.map(Address::getZipCode).orElse(null),
                address.map(Address::getCity).orElse(null),
                address.map(Address::getCountry).orElse(null));
    }

    /** One line per product (before discount), then the shipping when it was charged. */
    public static List<InvoiceLine> linesOf(final OrderEntity order) {
        final List<OrderItemEntity> items = order.getOrderItemEntities();
        final Stream<InvoiceLine> products = items.stream().map(InvoiceSnapshotUtils::productLineOf);
        final BigDecimal shippingCost = order.getShippingCost();
        if (shippingCost == null || shippingCost.signum() == 0) {
            return products.toList();
        }
        final BigDecimal rate = mainRateOf(items);
        final InvoiceLine shipping = lineOf(SHIPPING_DESIGNATION.formatted(order.getShippingProvider(), order.getShippingType()),
                1, shippingCost, rate);
        return Stream.concat(products, Stream.of(shipping)).toList();
    }

    /**
     * Rate of the shipping: the rate group with the largest product amount, the highest rate on
     * a tie (same rule as {@link VatCalculationUtils#compute}).
     */
    public static BigDecimal mainRateOf(final List<OrderItemEntity> items) {
        return items.stream()
                .collect(Collectors.groupingBy(item -> VatCalculationUtils.rateOf(item.getVatRate()),
                        Collectors.reducing(BigDecimal.ZERO, OrderItemEntity::getSubtotal, BigDecimal::add)))
                .entrySet().stream()
                .min(MAIN_RATE_FIRST)
                .map(Map.Entry::getKey)
                .orElseGet(() -> VatCalculationUtils.rateOf(null));
    }

    /** Label of the discount printed on the invoice; null when the order had none. */
    public static String discountLabelOf(final OrderEntity order) {
        if (discountAmountOf(order).signum() == 0) {
            return null;
        }
        return order.getLoyaltyTierKey() != null ? LOYALTY_DISCOUNT_LABEL.formatted(order.getLoyaltyTierKey())
                : order.getDiscountKey();
    }

    /** Discount granted (VAT included), 0 without discount. */
    public static BigDecimal discountAmountOf(final OrderEntity order) {
        return Optional.ofNullable(order.getDiscountAmount()).orElse(BigDecimal.ZERO);
    }

    /** Store credit the order was paid with, null without (nothing printed). */
    public static BigDecimal paidByStoreCreditOf(final OrderEntity order) {
        final BigDecimal credit = OrderPaymentUtils.storeCreditOf(order);
        return credit.signum() > 0 ? credit : null;
    }

    /**
     * The order's frozen VAT per rate; recomputed from its lines only for an order placed before
     * VAT existed and never backfilled.
     */
    public static List<VatBreakdownLine> vatBreakdownOf(final OrderEntity order) {
        if (order.getVatBreakdown() != null && !order.getVatBreakdown().isEmpty()) {
            return order.getVatBreakdown();
        }
        final BigDecimal shipping = Optional.ofNullable(order.getShippingCost()).orElse(BigDecimal.ZERO);
        final List<OrderItemPriceDto> items = order.getOrderItemEntities().stream()
                .map(item -> OrderItemPriceDto.builder()
                        .unitPrice(item.getUnitPrice())
                        .quantity(item.getQuantity())
                        .vatRate(item.getVatRate())
                        .build())
                .toList();
        return VatCalculationUtils.compute(items, order.getTotalAmount().getAmount().subtract(shipping), shipping).breakdown();
    }

    /**
     * Lines of the credit note of an accepted return: each returned line at its refunded amount
     * (after its share of the discount, {@link ReturnRefund#lines()}), then the refunded shipping at
     * the order's main rate. Their amounts add up to {@link ReturnRefund#refundAmount()}.
     */
    public static List<InvoiceLine> creditNoteLinesOf(final OrderEntity order, final ReturnRefund refund) {
        final Map<Long, OrderItemEntity> itemsById = order.getOrderItemEntities().stream()
                .collect(Collectors.toMap(OrderItemEntity::getId, Function.identity()));
        final Stream<InvoiceLine> products = refund.lines().stream()
                .map(line -> {
                    final OrderItemEntity item = itemsById.get(line.lineId());
                    return refundedLineOf(designationOf(item), line.quantity(), line.amountInclTax(),
                            VatCalculationUtils.rateOf(item.getVatRate()));
                });
        if (refund.shippingAmount().signum() == 0) {
            return products.toList();
        }
        final InvoiceLine shipping = refundedLineOf(SHIPPING_DESIGNATION.formatted(order.getShippingProvider(), order.getShippingType()),
                1, refund.shippingAmount(), mainRateOf(order.getOrderItemEntities()));
        return Stream.concat(products, Stream.of(shipping)).toList();
    }

    /** Σ excluding VAT and Σ VAT of {@code breakdown}. */
    public static BigDecimal sumOf(final List<VatBreakdownLine> breakdown, final Function<VatBreakdownLine, BigDecimal> amount) {
        return breakdown.stream().map(amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static InvoiceLine productLineOf(final OrderItemEntity item) {
        return lineOf(designationOf(item), item.getQuantity(), item.getUnitPrice(), VatCalculationUtils.rateOf(item.getVatRate()));
    }

    /** Product name frozen at order time, else the product's current name. */
    private static String designationOf(final OrderItemEntity item) {
        return item.getProductName() != null ? item.getProductName()
                : item.getProductEntity() != null ? item.getProductEntity().getName() : null;
    }

    /** Line whose total is given (a refund): the unit price is the total divided by the quantity. */
    private static InvoiceLine refundedLineOf(final String designation, final int quantity, final BigDecimal totalInclTax,
                                              final BigDecimal rate) {
        final BigDecimal unitPriceInclTax = totalInclTax.divide(BigDecimal.valueOf(quantity), 2, RoundingMode.HALF_UP);
        return new InvoiceLine(designation, quantity, VatCalculationUtils.taxableAmountOf(unitPriceInclTax, rate),
                unitPriceInclTax, rate, VatCalculationUtils.taxableAmountOf(totalInclTax, rate), totalInclTax);
    }

    private static InvoiceLine lineOf(final String designation, final int quantity, final BigDecimal unitPriceInclTax,
                                      final BigDecimal rate) {
        final BigDecimal totalInclTax = unitPriceInclTax.multiply(BigDecimal.valueOf(quantity));
        return new InvoiceLine(designation, quantity, VatCalculationUtils.taxableAmountOf(unitPriceInclTax, rate),
                unitPriceInclTax, rate, VatCalculationUtils.taxableAmountOf(totalInclTax, rate), totalInclTax);
    }
}
