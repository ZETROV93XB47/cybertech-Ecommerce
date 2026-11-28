package com.novatech.cybertech.dto.response.order;

import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

/**
 * VAT of one rate group of an order or a quote (see {@link VatBreakdownLine}).
 * {@code amountInclTax = taxableAmount + vatAmount}; the lines' {@code amountInclTax} sum to the
 * total paid.
 */
@Schema(description = "VAT of the part of the total taxed at one rate (discount allocated pro rata, shipping at the main rate).")
public record VatBreakdownDto(
        @Schema(description = "VAT rate in percent.", example = "20.00")
        BigDecimal rate,
        @Schema(description = "Amount excluding VAT: round(amountInclTax / (1 + rate / 100), 2, HALF_UP).", example = "80.00")
        BigDecimal taxableAmount,
        @Schema(description = "VAT: amountInclTax - taxableAmount.", example = "16.00")
        BigDecimal vatAmount,
        @Schema(description = "Amount paid at this rate, VAT included.", example = "96.00")
        BigDecimal amountInclTax
) {

    public static VatBreakdownDto from(final VatBreakdownLine line) {
        return new VatBreakdownDto(line.rate(), line.taxableAmount(), line.vatAmount(), line.amountInclTax());
    }

    /** {@code null} (order placed before VAT existed) stays {@code null}. */
    public static List<VatBreakdownDto> fromAll(final List<VatBreakdownLine> lines) {
        return lines == null ? null : lines.stream().map(VatBreakdownDto::from).toList();
    }
}
