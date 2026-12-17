package com.novatech.cybertech.utils;

import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Template variables of the VAT block of the order e-mails ({@code templates/email/fragments/vat.html}).
 * Only the values present are set: an order without frozen VAT hides the block.
 */
public final class NotificationVatUtils {

    public static final String TOTAL_EXCL_TAX = "totalExclTax";
    public static final String TOTAL_VAT = "totalVat";
    public static final String VAT_BREAKDOWN = "vatBreakdown";

    private NotificationVatUtils() {
    }

    /** {@code variables} plus the VAT variables that are not null, as a new mutable map. */
    public static Map<String, Object> withVat(final Map<String, Object> variables, final BigDecimal totalExclTax,
                                              final BigDecimal totalVat, final List<VatBreakdownLine> vatBreakdown) {
        final Map<String, Object> all = new HashMap<>(variables);
        if (totalExclTax != null && totalVat != null) {
            all.put(TOTAL_EXCL_TAX, totalExclTax);
            all.put(TOTAL_VAT, totalVat);
        }
        if (vatBreakdown != null) {
            all.put(VAT_BREAKDOWN, vatBreakdown);
        }
        return all;
    }
}
