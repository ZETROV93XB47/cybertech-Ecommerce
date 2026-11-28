package com.novatech.cybertech.entities.valueObjects;

import java.io.Serializable;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * VAT of one rate group of an order: the part of the amount paid (VAT included) taxed at
 * {@link #rate}. Frozen on the order ({@code OrderEntity#vatBreakdown}, JSON column) so a later
 * change of a category's rate never rewrites a past order.
 *
 * <p>Invariant: {@code amountInclTax = taxableAmount + vatAmount}. Every amount is normalised to
 * 2 decimals: the MySQL JSON column may read {@code 20.00} back as {@code 20.0}. Serializable:
 * Hypersistence's {@code JsonType} requires it to snapshot the attribute.
 *
 * @param rate          VAT rate in percent (e.g. {@code 20.00}).
 * @param taxableAmount amount excluding VAT: {@code round(amountInclTax / (1 + rate / 100), 2, HALF_UP)}.
 * @param vatAmount     {@code amountInclTax - taxableAmount}.
 * @param amountInclTax amount paid, VAT included, for this rate (after discount, shipping included
 *                      for the order's main rate).
 */
public record VatBreakdownLine(BigDecimal rate, BigDecimal taxableAmount, BigDecimal vatAmount, BigDecimal amountInclTax)
        implements Serializable {

    private static final int SCALE = 2;

    public VatBreakdownLine {
        rate = scaled(rate);
        taxableAmount = scaled(taxableAmount);
        vatAmount = scaled(vatAmount);
        amountInclTax = scaled(amountInclTax);
    }

    private static BigDecimal scaled(final BigDecimal value) {
        return Objects.requireNonNull(value).setScale(SCALE, RoundingMode.HALF_UP);
    }
}
