package com.novatech.cybertech.utils;

import com.novatech.cybertech.dto.data.ReturnRefund;
import com.novatech.cybertech.dto.data.ReturnRefundLine;
import com.novatech.cybertech.dto.data.ReturnRefundLineAmount;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReturnRefundCalculationUtilsTest {

    private static final BigDecimal VAT_20 = new BigDecimal("20.00");
    private static final BigDecimal VAT_5_5 = new BigDecimal("5.50");

    @Test
    void singleLine_partialReturn_refundsTheUnitsWithoutShipping() {
        final ReturnRefund refund = ReturnRefundCalculationUtils.compute(
                List.of(line(1L, "100.00", 2, 0, 1)), null, new BigDecimal("10.00"), new BigDecimal("210.00"));

        assertThat(refund.refundAmount()).isEqualByComparingTo("100.00");
        assertThat(refund.productsAmount()).isEqualByComparingTo("100.00");
        assertThat(refund.shippingAmount()).isEqualByComparingTo("0.00");
        assertThat(refund.totalReturn()).isFalse();
        assertVatAddsUp(refund);
    }

    @Test
    void singleLine_everyUnitReturned_isATotalReturnWithTheShipping() {
        final ReturnRefund refund = ReturnRefundCalculationUtils.compute(
                List.of(line(1L, "100.00", 1, 0, 1)), null, new BigDecimal("10.00"), new BigDecimal("110.00"));

        assertThat(refund.totalReturn()).isTrue();
        assertThat(refund.refundAmount()).isEqualByComparingTo("110.00");
        assertThat(refund.shippingAmount()).isEqualByComparingTo("10.00");
        assertThat(refund.productsAmount()).isEqualByComparingTo("100.00");
        assertVatAddsUp(refund);
    }

    @Test
    void discount_isAllocatedProRataSmallestLineFirst() {
        // A 1 x 400 + B 2 x 50 = 500, discount 50: B (smallest) 50 * 100 / 500 = 10.00, A the remainder 40.00.
        final ReturnRefund refund = ReturnRefundCalculationUtils.compute(
                List.of(line(1L, "400.00", 1, 0, 0), line(2L, "50.00", 2, 0, 1)),
                new BigDecimal("50.00"), new BigDecimal("10.00"), new BigDecimal("460.00"));

        assertThat(refund.refundAmount()).isEqualByComparingTo("45.00");
        assertThat(refund.totalReturn()).isFalse();
        assertThat(refund.lines()).containsExactly(new ReturnRefundLineAmount(2L, 1, new BigDecimal("45.00")));
    }

    @Test
    void lines_oneAmountPerReturnedLine_afterItsShareOfTheDiscount() {
        // A 1 x 400 (net 360) and B 2 x 50 (net 90): both returned, A fully, B one unit (45).
        final ReturnRefund refund = ReturnRefundCalculationUtils.compute(
                List.of(line(1L, "400.00", 1, 0, 1), line(2L, "50.00", 2, 0, 1)),
                new BigDecimal("50.00"), new BigDecimal("10.00"), new BigDecimal("460.00"));

        assertThat(refund.lines()).containsExactly(
                new ReturnRefundLineAmount(1L, 1, new BigDecimal("360.00")),
                new ReturnRefundLineAmount(2L, 1, new BigDecimal("45.00")));
        assertLinesAddUp(refund);
    }

    @Test
    void twoPartialReturns_addUpToTheTotalPaid() {
        final BigDecimal discount = new BigDecimal("50.00");
        final BigDecimal shipping = new BigDecimal("10.00");
        final ReturnRefund first = ReturnRefundCalculationUtils.compute(
                List.of(line(1L, "400.00", 1, 0, 0), line(2L, "50.00", 2, 0, 1)), discount, shipping, new BigDecimal("460.00"));
        final ReturnRefund second = ReturnRefundCalculationUtils.compute(
                List.of(line(1L, "400.00", 1, 0, 1), line(2L, "50.00", 2, 1, 1)), discount, shipping,
                new BigDecimal("460.00").subtract(first.refundAmount()));

        assertThat(second.totalReturn()).isTrue();
        assertThat(second.refundAmount()).isEqualByComparingTo("415.00");
        assertThat(second.shippingAmount()).isEqualByComparingTo("10.00");
        assertThat(second.productsAmount()).isEqualByComparingTo("405.00");
        assertThat(first.refundAmount().add(second.refundAmount())).isEqualByComparingTo("460.00");
        assertVatAddsUp(second);
    }

    @Test
    void multiLine_unitByUnitReturns_spreadTheCentRemainder() {
        // A 3 x 10 + B 1 x 50 = 80, discount 1.00: A 1 * 30 / 80 = 0.375 -> 0.38, net A 29.62.
        final List<BigDecimal> refunds = List.of(0, 1, 2).stream()
                .map(before -> ReturnRefundCalculationUtils.compute(
                        List.of(line(1L, "10.00", 3, before, 1), line(2L, "50.00", 1, 0, 0)),
                        BigDecimal.ONE, BigDecimal.ZERO, new BigDecimal("79.00")).refundAmount())
                .toList();

        assertThat(refunds).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("9.87"), new BigDecimal("9.88"), new BigDecimal("9.87"));
        assertThat(refunds.stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("29.62");
    }

    @Test
    void loyaltyRewardCoveringTheProducts_refundsOnlyWhatWasPaid() {
        // A reward larger than the products is clamped to them: only the shipping was paid.
        final ReturnRefund refund = ReturnRefundCalculationUtils.compute(
                List.of(line(1L, "80.00", 1, 0, 1)), new BigDecimal("100.00"), new BigDecimal("10.00"), new BigDecimal("10.00"));

        assertThat(refund.totalReturn()).isTrue();
        assertThat(refund.refundAmount()).isEqualByComparingTo("10.00");
        assertThat(refund.shippingAmount()).isEqualByComparingTo("10.00");
        assertThat(refund.productsAmount()).isEqualByComparingTo("0.00");
    }

    @Test
    void partialReturn_isCappedAtWhatIsLeftPaid_afterAnUpdateOrderRefund() {
        final ReturnRefund refund = ReturnRefundCalculationUtils.compute(
                List.of(line(1L, "100.00", 2, 0, 1), line(2L, "10.00", 1, 0, 0)), null, null, new BigDecimal("60.00"));

        assertThat(refund.refundAmount()).isEqualByComparingTo("60.00");
        assertThat(refund.totalReturn()).isFalse();
        // Capped: the computed 100 of line 1 becomes the 60 still paid.
        assertThat(refund.lines()).containsExactly(new ReturnRefundLineAmount(1L, 1, new BigDecimal("60.00")));
    }

    @Test
    void lines_cappedRefund_isSplitProRata_theLastLineTakingTheRemainder() {
        // Computed 100 + 50 = 150, only 100 left paid: 100 * 100 / 150 = 66.67, then 33.33.
        final ReturnRefund refund = ReturnRefundCalculationUtils.compute(
                List.of(line(1L, "100.00", 2, 0, 1), line(2L, "50.00", 2, 0, 1)), null, null, new BigDecimal("100.00"));

        assertThat(refund.lines()).containsExactly(
                new ReturnRefundLineAmount(1L, 1, new BigDecimal("66.67")),
                new ReturnRefundLineAmount(2L, 1, new BigDecimal("33.33")));
        assertVatAddsUp(refund);
    }

    @Test
    void totalReturn_isExactlyWhatIsLeftPaid_afterAnUpdateOrderRefund() {
        final ReturnRefund refund = ReturnRefundCalculationUtils.compute(
                List.of(line(1L, "100.00", 2, 0, 2)), null, new BigDecimal("5.00"), new BigDecimal("150.00"));

        assertThat(refund.totalReturn()).isTrue();
        assertThat(refund.refundAmount()).isEqualByComparingTo("150.00");
        assertThat(refund.shippingAmount()).isEqualByComparingTo("5.00");
        assertThat(refund.productsAmount()).isEqualByComparingTo("145.00");
        assertLinesAddUp(refund);
    }

    @Test
    void nothingLeftPaid_refundsZero() {
        final ReturnRefund refund = ReturnRefundCalculationUtils.compute(
                List.of(line(1L, "100.00", 2, 0, 1)), null, null, BigDecimal.ZERO);

        assertThat(refund.refundAmount()).isEqualByComparingTo("0.00");
    }

    @Test
    void vat_usesTheFrozenRateOfEachReturnedLine() {
        final ReturnRefund refund = ReturnRefundCalculationUtils.compute(
                List.of(line(1L, "120.00", 1, 0, 1), new ReturnRefundLine(2L, new BigDecimal("10.55"), 1, VAT_5_5, 0, 1),
                        line(3L, "50.00", 1, 0, 0)),
                null, null, new BigDecimal("180.55"));

        assertThat(refund.refundAmount()).isEqualByComparingTo("130.55");
        assertThat(refund.vat().breakdown()).extracting(VatBreakdownLine::rate)
                .usingElementComparator(BigDecimal::compareTo).containsExactly(VAT_20, VAT_5_5);
        assertVatAddsUp(refund);
    }

    private static ReturnRefundLine line(final Long id, final String unitPrice, final int ordered, final int settled, final int returned) {
        return new ReturnRefundLine(id, new BigDecimal(unitPrice), ordered, VAT_20, settled, returned);
    }

    private static void assertVatAddsUp(final ReturnRefund refund) {
        assertThat(refund.vat().totalExclTax().add(refund.vat().totalVat())).isEqualByComparingTo(refund.refundAmount());
        assertThat(refund.vat().breakdown().stream().map(VatBreakdownLine::amountInclTax).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(refund.refundAmount());
        assertLinesAddUp(refund);
    }

    /** The credit note lines (per returned line) add up exactly to the products part of the refund. */
    private static void assertLinesAddUp(final ReturnRefund refund) {
        assertThat(refund.lines().stream().map(ReturnRefundLineAmount::amountInclTax).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(refund.productsAmount());
    }
}
