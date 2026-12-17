package com.novatech.cybertech.utils;

import com.novatech.cybertech.dto.data.VatSummary;
import com.novatech.cybertech.dto.request.order.OrderItemPriceDto;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class VatCalculationUtilsTest {

    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private static OrderItemPriceDto line(final String unitPrice, final int quantity, final String vatRate) {
        return OrderItemPriceDto.builder()
                .productUuid(UUID.randomUUID())
                .unitPrice(new BigDecimal(unitPrice))
                .quantity(quantity)
                .vatRate(vatRate == null ? null : new BigDecimal(vatRate))
                .build();
    }

    private static VatBreakdownLine vat(final String rate, final String taxable, final String vatAmount, final String inclTax) {
        return new VatBreakdownLine(new BigDecimal(rate), new BigDecimal(taxable), new BigDecimal(vatAmount), new BigDecimal(inclTax));
    }

    private static VatSummary compute(final List<OrderItemPriceDto> items, final String productsPaid, final String shipping) {
        return VatCalculationUtils.compute(items, new BigDecimal(productsPaid), new BigDecimal(shipping));
    }

    /** Σ amountInclTax = what is paid, and totals are the sums of the lines. */
    private static void assertConsistent(final VatSummary summary, final String paid) {
        assertThat(summary.breakdown().stream().map(VatBreakdownLine::amountInclTax).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(paid);
        assertThat(summary.totalExclTax().add(summary.totalVat())).isEqualByComparingTo(paid);
        assertThat(summary.breakdown()).allSatisfy(l -> {
            assertThat(l.taxableAmount().add(l.vatAmount())).isEqualByComparingTo(l.amountInclTax());
            assertThat(l.amountInclTax().signum()).isPositive();
        });
    }

    @Test
    @DisplayName("single rate: HT = round(TTC / 1.2), VAT = TTC - HT")
    void singleRate() {
        final VatSummary summary = compute(List.of(line("100.00", 1, "20.00")), "100.00", "0.00");

        assertThat(summary.breakdown()).containsExactly(vat("20.00", "83.33", "16.67", "100.00"));
        assertThat(summary.totalExclTax()).isEqualTo(new BigDecimal("83.33"));
        assertThat(summary.totalVat()).isEqualTo(new BigDecimal("16.67"));
    }

    @Test
    @DisplayName("shipping is taxed with the products, at the main rate")
    void shippingInMainGroup() {
        final VatSummary summary = compute(List.of(line("40.00", 2, "20.00")), "80.00", "16.00");

        assertThat(summary.breakdown()).containsExactly(vat("20.00", "80.00", "16.00", "96.00"));
        assertConsistent(summary, "96.00");
    }

    @Test
    @DisplayName("two rates: discount allocated pro rata, shipping on the largest group, highest rate first")
    void twoRatesProRataDiscount() {
        // gross 100.00 @20 + 50.00 @5.5 = 150.00, discount 10.00 → 5.5 % group takes
        // round(10 * 50 / 150) = 3.33, the main (20 %) group the remaining 6.67, plus shipping.
        final VatSummary summary = compute(List.of(line("100.00", 1, "20.00"), line("25.00", 2, "5.50")), "140.00", "5.00");

        assertThat(summary.breakdown()).containsExactly(
                vat("20.00", "81.94", "16.39", "98.33"),
                vat("5.50", "44.24", "2.43", "46.67"));
        assertThat(summary.totalExclTax()).isEqualTo(new BigDecimal("126.18"));
        assertThat(summary.totalVat()).isEqualTo(new BigDecimal("18.82"));
        assertConsistent(summary, "145.00");
    }

    @Test
    @DisplayName("cent remainder: each share is computed on what is left, the main group takes the rest")
    void centRemainder() {
        // Three groups of 10.00, discount 0.10: 0.03 (5.5 %), then round(0.07 * 10 / 20) = 0.04 (10 %),
        // the main group (tie → highest rate, 20 %) takes the 0.03 left.
        final VatSummary summary = compute(
                List.of(line("10.00", 1, "20.00"), line("10.00", 1, "5.50"), line("10.00", 1, "10.00")), "29.90", "0.00");

        assertThat(summary.breakdown()).containsExactly(
                vat("20.00", "8.31", "1.66", "9.97"),
                vat("10.00", "9.05", "0.91", "9.96"),
                vat("5.50", "9.45", "0.52", "9.97"));
        assertConsistent(summary, "29.90");
    }

    @Test
    @DisplayName("tie on the largest group: shipping goes to the highest rate")
    void tieGoesToHighestRate() {
        final VatSummary summary = compute(List.of(line("50.00", 1, "5.50"), line("50.00", 1, "20.00")), "100.00", "10.00");

        assertThat(summary.breakdown()).extracting(VatBreakdownLine::rate, VatBreakdownLine::amountInclTax)
                .containsExactly(
                        tuple(new BigDecimal("20.00"), new BigDecimal("60.00")),
                        tuple(new BigDecimal("5.50"), new BigDecimal("50.00")));
    }

    @Test
    @DisplayName("free shipping: only the products are taxed")
    void freeShipping() {
        final VatSummary summary = compute(List.of(line("60.00", 1, "20.00")), "60.00", "0.00");

        assertThat(summary.breakdown()).containsExactly(vat("20.00", "50.00", "10.00", "60.00"));
        assertConsistent(summary, "60.00");
    }

    @Test
    @DisplayName("100 % discount: only the shipping fee is taxed, at the main rate; empty groups are left out")
    void fullDiscountOnlyShippingTaxed() {
        final VatSummary summary = compute(List.of(line("100.00", 1, "20.00"), line("50.00", 1, "5.50")), "0.00", "10.00");

        assertThat(summary.breakdown()).containsExactly(vat("20.00", "8.33", "1.67", "10.00"));
        assertConsistent(summary, "10.00");
    }

    @Test
    @DisplayName("100 % discount and free shipping: nothing paid, no VAT line, totals 0.00")
    void nothingPaid() {
        final VatSummary summary = compute(List.of(line("100.00", 1, "20.00")), "0.00", "0.00");

        assertThat(summary.breakdown()).isEmpty();
        assertThat(summary.totalExclTax()).isEqualTo(ZERO);
        assertThat(summary.totalVat()).isEqualTo(ZERO);
    }

    @Test
    @DisplayName("HALF_UP: 1.23 / 1.2 = 1.025 → 1.03 (HALF_EVEN would give 1.02)")
    void roundsHalfUp() {
        final VatSummary summary = compute(List.of(line("1.23", 1, "20.00")), "1.23", "0.00");

        assertThat(summary.breakdown()).containsExactly(vat("20.00", "1.03", "0.20", "1.23"));
    }

    @Test
    @DisplayName("rate 0: no VAT, the whole amount is taxable")
    void zeroRate() {
        final VatSummary summary = compute(List.of(line("30.00", 1, "0")), "30.00", "4.99");

        assertThat(summary.breakdown()).containsExactly(vat("0.00", "34.99", "0.00", "34.99"));
        assertThat(summary.totalVat()).isEqualTo(ZERO);
    }

    @Test
    @DisplayName("a null rate is the default 20 %, and 20 / 20.00 are one group")
    void nullRateIsDefaultAndScaleIgnored() {
        final VatSummary summary = compute(List.of(line("12.00", 1, null), line("12.00", 1, "20"), line("12.00", 1, "20.00")), "36.00", "0.00");

        assertThat(summary.breakdown()).containsExactly(vat("20.00", "30.00", "6.00", "36.00"));
    }

    @Test
    @DisplayName("no line: the shipping fee alone, at the default rate")
    void noLine() {
        final VatSummary summary = compute(List.of(), "0.00", "12.00");

        assertThat(summary.breakdown()).containsExactly(vat("20.00", "10.00", "2.00", "12.00"));
    }

    @Test
    @DisplayName("any discount from 0 to 100 %: cents add up, no group below zero")
    void invariantsOverDiscountSweep() {
        final List<OrderItemPriceDto> items = List.of(
                line("0.07", 1, "5.50"), line("19.99", 3, "10.00"), line("333.33", 1, "20.00"), line("0.01", 1, "2.10"));
        final BigDecimal gross = new BigDecimal("393.38");
        IntStream.rangeClosed(0, 39338).filter(cents -> cents % 7 == 0 || cents > 39330).forEach(cents -> {
            final BigDecimal productsPaid = gross.subtract(BigDecimal.valueOf(cents, 2));
            final VatSummary summary = VatCalculationUtils.compute(items, productsPaid, new BigDecimal("4.99"));
            assertConsistent(summary, productsPaid.add(new BigDecimal("4.99")).toPlainString());
        });
    }
}
