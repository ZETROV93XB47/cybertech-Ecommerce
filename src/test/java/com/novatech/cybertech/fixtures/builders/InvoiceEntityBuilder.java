package com.novatech.cybertech.fixtures.builders;

import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.entities.valueObjects.InvoiceBuyer;
import com.novatech.cybertech.entities.valueObjects.InvoiceLine;
import com.novatech.cybertech.entities.valueObjects.InvoiceSeller;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Test fixture builder for {@link InvoiceEntity}: a 2-line invoice (1 234,56 € laptop at 20 %,
 * 5,50 € shipping) with a 34,56 € discount, totals consistent with its VAT breakdown.
 */
public final class InvoiceEntityBuilder {

    public static final String NUMBER = "FA-2026-000042";

    private InvoiceEntityBuilder() {
    }

    public static InvoiceEntity aValidInvoice() {
        return aValidInvoiceBuilder().build();
    }

    public static InvoiceEntity.InvoiceEntityBuilder<?, ?> aValidInvoiceBuilder() {
        return InvoiceEntity.builder()
                .uuid(UUID.randomUUID())
                .number(NUMBER)
                .issuedAt(LocalDateTime.of(2026, 12, 17, 10, 30))
                .orderUuid(UUID.fromString("11111111-2222-3333-4444-555555555555"))
                .orderDate(LocalDateTime.of(2026, 12, 15, 9, 0))
                .seller(new InvoiceSeller("CyberTech SAS", "SAS au capital de 50 000 €", "12 rue de l'Innovation", "75011",
                        "Paris", "France", "912 345 678", "RCS Paris 912 345 678", "FR74912345678", "facturation@cybertech.local"))
                .buyer(new InvoiceBuyer("Hélène Dupré", "3 avenue des Érables", "69003", "Lyon", "France"))
                .lines(List.of(
                        new InvoiceLine("Lenovo ThinkBook 14 — édition spéciale", 1, new BigDecimal("1028.80"),
                                new BigDecimal("1234.56"), new BigDecimal("20.00"), new BigDecimal("1028.80"), new BigDecimal("1234.56")),
                        new InvoiceLine("Livraison DHL STANDARD", 1, new BigDecimal("4.58"), new BigDecimal("5.50"),
                                new BigDecimal("20.00"), new BigDecimal("4.58"), new BigDecimal("5.50"))))
                .discountLabel("BLACK_FRIDAY")
                .discountAmount(new BigDecimal("34.56"))
                .totalExclTax(new BigDecimal("1004.58"))
                .totalVat(new BigDecimal("200.92"))
                .totalInclTax(new BigDecimal("1205.50"))
                .currency("EUR")
                .vatBreakdown(List.of(new VatBreakdownLine(new BigDecimal("20.00"), new BigDecimal("1004.58"),
                        new BigDecimal("200.92"), new BigDecimal("1205.50"))))
                .paidAt(LocalDateTime.of(2026, 12, 15, 9, 1))
                .lateIssue(false);
    }
}
