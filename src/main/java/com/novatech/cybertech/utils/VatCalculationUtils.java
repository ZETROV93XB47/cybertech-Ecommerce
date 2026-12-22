package com.novatech.cybertech.utils;

import com.novatech.cybertech.dto.data.VatSummary;
import com.novatech.cybertech.dto.request.order.OrderItemPriceDto;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static com.novatech.cybertech.constants.CyberTechAppConstants.DEFAULT_VAT_RATE;

/**
 * VAT of an order, derived from what the customer actually pays: catalogue prices, shipping fees
 * and order totals are VAT-inclusive, so nothing paid changes, only how it splits.
 *
 * <p>Rules (see {@code docs/vat.md}):
 * <ol>
 *   <li>Lines are grouped by VAT rate; a group's gross amount is the sum of its lines
 *       ({@code unitPrice * quantity}).</li>
 *   <li>The discount (campaign or loyalty reward) is the gross total minus the products amount
 *       paid. It is allocated to the groups pro rata to their gross amount, smallest group first,
 *       each share computed on what is left ({@code leftDiscount * group / leftGross}, rounded
 *       HALF_UP); the last group (the main one) takes the remainder, so the cents add up exactly
 *       and no group goes below zero.</li>
 *   <li>Shipping is taxed at the main rate: the group with the largest gross amount, the highest
 *       rate on a tie.</li>
 *   <li>Per group: {@code taxableAmount = round(amountInclTax / (1 + rate / 100), 2, HALF_UP)} and
 *       {@code vatAmount = amountInclTax - taxableAmount}. Groups with nothing to pay are left out.</li>
 * </ol>
 * The breakdown's {@code amountInclTax} always sums to {@code productsAmountInclTax + shippingCost}.
 */
public final class VatCalculationUtils {

    private static final int SCALE = 2;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Smallest gross amount first (lowest rate on a tie): the last group is the main one. */
    private static final Comparator<Map.Entry<BigDecimal, BigDecimal>> ALLOCATION_ORDER =
            Map.Entry.<BigDecimal, BigDecimal>comparingByValue().thenComparing(Map.Entry.comparingByKey());

    private VatCalculationUtils() {
    }

    /**
     * @param items                 the priced lines; a {@code null} {@code vatRate} means
     *                              {@link com.novatech.cybertech.constants.CyberTechAppConstants#DEFAULT_VAT_RATE}.
     * @param productsAmountInclTax what is paid for the products, after discount (VAT included).
     * @param shippingCost          shipping fee paid (VAT included), {@code 0} when free.
     */
    public static VatSummary compute(final List<OrderItemPriceDto> items, final BigDecimal productsAmountInclTax,
                                     final BigDecimal shippingCost) {
        final Map<BigDecimal, BigDecimal> grossByRate = items.stream()
                .collect(Collectors.groupingBy(item -> rateOf(item.getVatRate()),
                        Collectors.reducing(BigDecimal.ZERO,
                                item -> item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())), BigDecimal::add)));
        final List<Map.Entry<BigDecimal, BigDecimal>> groups = grossByRate.entrySet().stream().sorted(ALLOCATION_ORDER).toList();
        if (groups.isEmpty()) {
            return summaryOf(lineOf(DEFAULT_VAT_RATE, shippingCost).stream().toList());
        }

        final BigDecimal gross = grossByRate.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal leftDiscount = gross.subtract(productsAmountInclTax);
        BigDecimal leftGross = gross;
        final List<VatBreakdownLine> lines = new ArrayList<>();
        // A loop, not a stream: each share depends on what the previous groups left.
        for (int i = 0; i < groups.size(); i++) {
            final BigDecimal rate = groups.get(i).getKey();
            final BigDecimal groupGross = groups.get(i).getValue();
            final boolean main = i == groups.size() - 1;
            final BigDecimal share = main ? leftDiscount : shareOf(leftDiscount, groupGross, leftGross);
            leftDiscount = leftDiscount.subtract(share);
            leftGross = leftGross.subtract(groupGross);
            final BigDecimal amountInclTax = groupGross.subtract(share).add(main ? shippingCost : BigDecimal.ZERO);
            lineOf(rate, amountInclTax).ifPresent(lines::add);
        }
        lines.sort(Comparator.comparing(VatBreakdownLine::rate).reversed());
        return summaryOf(lines);
    }

    /** Amount excluding VAT of {@code amountInclTax} at {@code rate} percent, rounded HALF_UP to the cent. */
    public static BigDecimal taxableAmountOf(final BigDecimal amountInclTax, final BigDecimal rate) {
        return amountInclTax.multiply(HUNDRED).divide(HUNDRED.add(rate), SCALE, RoundingMode.HALF_UP);
    }

    /** {@code rate} on 2 decimals, {@link com.novatech.cybertech.constants.CyberTechAppConstants#DEFAULT_VAT_RATE} when {@code null}. */
    public static BigDecimal rateOf(final BigDecimal rate) {
        return (rate == null ? DEFAULT_VAT_RATE : rate).setScale(SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal shareOf(final BigDecimal leftDiscount, final BigDecimal groupGross, final BigDecimal leftGross) {
        return leftGross.signum() == 0 ? BigDecimal.ZERO
                : leftDiscount.multiply(groupGross).divide(leftGross, SCALE, RoundingMode.HALF_UP);
    }

    private static Optional<VatBreakdownLine> lineOf(final BigDecimal rate, final BigDecimal amountInclTax) {
        if (amountInclTax.signum() == 0) {
            return Optional.empty();
        }
        final BigDecimal taxableAmount = taxableAmountOf(amountInclTax, rate);
        return Optional.of(new VatBreakdownLine(rate, taxableAmount, amountInclTax.subtract(taxableAmount), amountInclTax));
    }

    private static VatSummary summaryOf(final List<VatBreakdownLine> lines) {
        final BigDecimal totalExclTax = lines.stream().map(VatBreakdownLine::taxableAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(SCALE, RoundingMode.HALF_UP);
        final BigDecimal totalVat = lines.stream().map(VatBreakdownLine::vatAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(SCALE, RoundingMode.HALF_UP);
        return new VatSummary(totalExclTax, totalVat, List.copyOf(lines));
    }
}
