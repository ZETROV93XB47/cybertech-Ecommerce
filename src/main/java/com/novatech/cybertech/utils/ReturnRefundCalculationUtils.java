package com.novatech.cybertech.utils;

import com.novatech.cybertech.dto.data.ReturnRefund;
import com.novatech.cybertech.dto.data.ReturnRefundLineAmount;
import com.novatech.cybertech.dto.data.ReturnRefundLine;
import com.novatech.cybertech.dto.data.VatSummary;
import com.novatech.cybertech.dto.request.order.OrderItemPriceDto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Amount refunded by an accepted return (see {@code docs/returns.md}). Pure: the settlement
 * passes the order's current lines and amounts, nothing is read here.
 *
 * <ol>
 *   <li>The order's discount (campaign or loyalty reward, {@code discountAmount}) is allocated to
 *       its lines pro rata to their gross amount ({@code unitPrice * quantity}), the way
 *       {@link VatCalculationUtils} allocates it to its rate groups: smallest line first, each share
 *       {@code round(leftDiscount * line / leftGross, 2, HALF_UP)}, the last line takes the
 *       remainder. A line's net amount is its gross minus its share.</li>
 *   <li>The returned units of a line are priced cumulatively against the units already settled
 *       by earlier returns: {@code net(before + returned) - net(before)}, where
 *       {@code net(k) = round(lineNet * k / quantity, 2, HALF_UP)} and {@code net(quantity) = lineNet}.
 *       Successive partial returns of a line therefore add up to its exact net amount.</li>
 *   <li>Total return (every unit of every line accepted, this return included): the order's
 *       shipping is refunded too and the refund is exactly the remaining net paid amount, which
 *       absorbs any cent left over.</li>
 *   <li>Otherwise the refund is capped at the remaining net paid amount (refunds of an
 *       {@code updateOrder} or of earlier returns already deducted).</li>
 * </ol>
 * The VAT of the refund reuses {@link VatCalculationUtils#compute} on the returned units (their
 * frozen rates), the shipping part at the main rate.
 */
public final class ReturnRefundCalculationUtils {

    private static final int SCALE = 2;

    /** Smallest gross first, then line id: the last line takes the discount remainder. */
    private static final Comparator<ReturnRefundLine> ALLOCATION_ORDER =
            Comparator.comparing(ReturnRefundCalculationUtils::grossOf)
                    .thenComparing(ReturnRefundLine::lineId, Comparator.nullsFirst(Comparator.naturalOrder()));

    private ReturnRefundCalculationUtils() {
    }

    /**
     * @param lines            every current line of the order
     * @param discountAmount   discount of the order ({@code null} = none); clamped to [0, gross]
     * @param shippingCost     shipping paid on the order ({@code null} = none)
     * @param remainingNetPaid what the customer still has paid on the order: captured payments minus
     *                         effective refunds, minus what earlier accepted returns still have to refund
     */
    public static ReturnRefund compute(final List<ReturnRefundLine> lines, final BigDecimal discountAmount,
                                       final BigDecimal shippingCost, final BigDecimal remainingNetPaid) {
        final Map<ReturnRefundLine, BigDecimal> netByLine = allocateDiscount(lines, orZero(discountAmount));
        final List<ReturnRefundLine> returned = lines.stream().filter(line -> line.returnedQuantity() > 0).toList();
        final List<BigDecimal> computedByLine = returned.stream().map(line -> refundOfLine(line, netByLine.get(line))).toList();
        final BigDecimal productsComputed = computedByLine.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        final boolean totalReturn = !lines.isEmpty() && lines.stream()
                .allMatch(line -> line.alreadySettledQuantity() + line.returnedQuantity() >= line.orderedQuantity());
        final BigDecimal remaining = orZero(remainingNetPaid).max(BigDecimal.ZERO);

        final BigDecimal refundAmount;
        final BigDecimal shippingAmount;
        if (totalReturn) {
            refundAmount = remaining;
            shippingAmount = orZero(shippingCost).max(BigDecimal.ZERO).min(refundAmount);
        } else {
            refundAmount = productsComputed.min(remaining);
            shippingAmount = BigDecimal.ZERO;
        }
        final BigDecimal productsAmount = refundAmount.subtract(shippingAmount);

        final List<OrderItemPriceDto> returnedUnits = lines.stream()
                .filter(line -> line.returnedQuantity() > 0)
                .map(line -> OrderItemPriceDto.builder()
                        .unitPrice(line.unitPrice())
                        .quantity(line.returnedQuantity())
                        .vatRate(line.vatRate())
                        .build())
                .toList();
        final VatSummary vat = VatCalculationUtils.compute(returnedUnits, productsAmount, shippingAmount);
        return new ReturnRefund(scaled(refundAmount), scaled(productsAmount), scaled(shippingAmount), totalReturn, vat,
                lineAmounts(returned, computedByLine, scaled(productsAmount)));
    }

    /**
     * {@code productsAmount} split over the returned lines. Equal to each line's computed refund
     * unless the cap or a total return changed the sum: then pro rata to the computed amounts, the
     * last line taking the remainder, so the lines always add up to {@code productsAmount}.
     */
    private static List<ReturnRefundLineAmount> lineAmounts(final List<ReturnRefundLine> returned, final List<BigDecimal> computed,
                                                            final BigDecimal productsAmount) {
        final BigDecimal computedTotal = computed.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        final List<ReturnRefundLineAmount> amounts = new ArrayList<>();
        BigDecimal left = productsAmount;
        // A loop, not a stream: the last line takes what the previous ones left.
        for (int i = 0; i < returned.size(); i++) {
            final ReturnRefundLine line = returned.get(i);
            final boolean last = i == returned.size() - 1;
            final BigDecimal amount;
            if (last) {
                amount = left;
            } else if (computedTotal.compareTo(productsAmount) == 0) {
                amount = computed.get(i);
            } else {
                amount = computedTotal.signum() == 0 ? BigDecimal.ZERO
                        : productsAmount.multiply(computed.get(i)).divide(computedTotal, SCALE, RoundingMode.HALF_UP);
            }
            left = left.subtract(amount);
            amounts.add(new ReturnRefundLineAmount(line.lineId(), line.returnedQuantity(), scaled(amount)));
        }
        return List.copyOf(amounts);
    }

    /** Net amount of each line: its gross minus its share of {@code discount}. */
    private static Map<ReturnRefundLine, BigDecimal> allocateDiscount(final List<ReturnRefundLine> lines, final BigDecimal discount) {
        final List<ReturnRefundLine> ordered = lines.stream().sorted(ALLOCATION_ORDER).toList();
        final BigDecimal gross = ordered.stream().map(ReturnRefundCalculationUtils::grossOf).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal leftDiscount = discount.max(BigDecimal.ZERO).min(gross);
        BigDecimal leftGross = gross;
        final Map<ReturnRefundLine, BigDecimal> netByLine = new IdentityHashMap<>();
        // A loop, not a stream: each share depends on what the previous lines left.
        for (int i = 0; i < ordered.size(); i++) {
            final ReturnRefundLine line = ordered.get(i);
            final BigDecimal lineGross = grossOf(line);
            final boolean last = i == ordered.size() - 1;
            final BigDecimal share = last ? leftDiscount : shareOf(leftDiscount, lineGross, leftGross);
            leftDiscount = leftDiscount.subtract(share);
            leftGross = leftGross.subtract(lineGross);
            netByLine.put(line, lineGross.subtract(share));
        }
        return netByLine;
    }

    private static BigDecimal shareOf(final BigDecimal leftDiscount, final BigDecimal lineGross, final BigDecimal leftGross) {
        return leftGross.signum() == 0 ? BigDecimal.ZERO
                : leftDiscount.multiply(lineGross).divide(leftGross, SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal refundOfLine(final ReturnRefundLine line, final BigDecimal lineNet) {
        final int before = Math.min(line.alreadySettledQuantity(), line.orderedQuantity());
        final int after = Math.min(before + line.returnedQuantity(), line.orderedQuantity());
        return netOfUnits(lineNet, after, line.orderedQuantity()).subtract(netOfUnits(lineNet, before, line.orderedQuantity()));
    }

    /** Net amount of the first {@code units} of a line of {@code quantity} units. */
    private static BigDecimal netOfUnits(final BigDecimal lineNet, final int units, final int quantity) {
        if (units >= quantity) {
            return lineNet;
        }
        return lineNet.multiply(BigDecimal.valueOf(units)).divide(BigDecimal.valueOf(quantity), SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal grossOf(final ReturnRefundLine line) {
        return line.unitPrice().multiply(BigDecimal.valueOf(line.orderedQuantity()));
    }

    private static BigDecimal orZero(final BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal scaled(final BigDecimal value) {
        return value.setScale(SCALE, RoundingMode.HALF_UP);
    }
}
