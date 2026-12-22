package com.novatech.cybertech.entities.valueObjects;

import java.io.Serializable;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * One line of an invoice (a product, or the shipping), before the order's discount: the
 * discount is printed once below the lines, and the VAT per rate of the invoice
 * ({@code vatBreakdown}) is the one frozen on the order, after discount.
 *
 * <p>Amounts are normalised to 2 decimals (the JSON column may read {@code 20.00} back as
 * {@code 20.0}), like {@link VatBreakdownLine}.
 *
 * @param designation      product name frozen on the order line, or the shipping label
 * @param quantity         units
 * @param unitPriceExclTax unit price excluding VAT
 * @param unitPriceInclTax unit price including VAT (the price paid)
 * @param vatRate          VAT rate in percent
 * @param totalExclTax     line total excluding VAT
 * @param totalInclTax     line total including VAT
 */
public record InvoiceLine(String designation, int quantity, BigDecimal unitPriceExclTax, BigDecimal unitPriceInclTax,
                          BigDecimal vatRate, BigDecimal totalExclTax, BigDecimal totalInclTax) implements Serializable {

    private static final int SCALE = 2;

    public InvoiceLine {
        unitPriceExclTax = scaled(unitPriceExclTax);
        unitPriceInclTax = scaled(unitPriceInclTax);
        vatRate = scaled(vatRate);
        totalExclTax = scaled(totalExclTax);
        totalInclTax = scaled(totalInclTax);
    }

    private static BigDecimal scaled(final BigDecimal value) {
        return Objects.requireNonNull(value).setScale(SCALE, RoundingMode.HALF_UP);
    }
}
