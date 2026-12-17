package com.novatech.cybertech.dto.data;

import java.math.BigDecimal;

/**
 * One current line of an order, as {@code ReturnRefundCalculationUtils} needs it to price a return.
 *
 * @param lineId                 id of the order line (stable tie-break of the discount allocation)
 * @param unitPrice              unit price paid, VAT included
 * @param orderedQuantity        units of the line on the order (current: after any {@code updateOrder})
 * @param vatRate                VAT rate frozen on the line ({@code null} = default rate)
 * @param alreadySettledQuantity units of the line in the order's returns already accepted or refunded
 * @param returnedQuantity       units of the line in the return being settled (0 when not in it)
 */
public record ReturnRefundLine(Long lineId, BigDecimal unitPrice, int orderedQuantity, BigDecimal vatRate,
                               int alreadySettledQuantity, int returnedQuantity) {
}
