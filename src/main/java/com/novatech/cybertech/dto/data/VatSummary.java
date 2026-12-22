package com.novatech.cybertech.dto.data;

import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;

import java.math.BigDecimal;
import java.util.List;

/**
 * VAT of an amount paid, as computed by {@code VatCalculationUtils#compute}.
 *
 * @param totalExclTax sum of the breakdown's {@code taxableAmount}.
 * @param totalVat     sum of the breakdown's {@code vatAmount}.
 * @param breakdown    one line per VAT rate with a non-zero amount, highest rate first; empty when
 *                     nothing is paid.
 */
public record VatSummary(BigDecimal totalExclTax, BigDecimal totalVat, List<VatBreakdownLine> breakdown) {
}
