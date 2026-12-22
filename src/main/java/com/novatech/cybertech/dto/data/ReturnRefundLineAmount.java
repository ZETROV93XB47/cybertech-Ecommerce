package com.novatech.cybertech.dto.data;

import java.math.BigDecimal;

/**
 * Part of a return's {@code productsAmount} that refunds one order line (credit note line).
 *
 * @param lineId        id of the order line
 * @param quantity      units of the line returned by this return
 * @param amountInclTax refunded for these units, VAT included, after their share of the discount
 */
public record ReturnRefundLineAmount(Long lineId, int quantity, BigDecimal amountInclTax) {
}
