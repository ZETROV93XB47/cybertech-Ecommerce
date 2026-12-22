package com.novatech.cybertech.dto.data;

import java.math.BigDecimal;
import java.util.List;

/**
 * What an accepted return refunds, computed by {@code ReturnRefundCalculationUtils#compute}.
 *
 * @param refundAmount   total refunded: {@code productsAmount + shippingAmount}
 * @param productsAmount part that refunds the returned units (after their share of the discount)
 * @param shippingAmount part that refunds the order's shipping (total return only, 0 otherwise)
 * @param totalReturn    this return completes the return of every unit of the order
 * @param vat            VAT of {@code refundAmount}, from the lines' frozen rates
 * @param lines          {@code productsAmount} per returned line (sums to it exactly), for the credit note
 */
public record ReturnRefund(BigDecimal refundAmount, BigDecimal productsAmount, BigDecimal shippingAmount,
                           boolean totalReturn, VatSummary vat, List<ReturnRefundLineAmount> lines) {
}
