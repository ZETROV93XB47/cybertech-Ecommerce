package com.novatech.cybertech.fixtures.builders;

import com.novatech.cybertech.entities.CreditNoteEntity;
import com.novatech.cybertech.entities.valueObjects.InvoiceBuyer;
import com.novatech.cybertech.entities.valueObjects.InvoiceLine;
import com.novatech.cybertech.entities.valueObjects.InvoiceSeller;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Test fixture builder for {@link CreditNoteEntity}: the return of the laptop of
 * {@link InvoiceEntityBuilder}'s invoice, refunded 1 200,00 € after its share of the discount.
 */
public final class CreditNoteEntityBuilder {

    public static final String NUMBER = "AV-2026-000007";

    private CreditNoteEntityBuilder() {
    }

    public static CreditNoteEntity aValidCreditNote() {
        return aValidCreditNoteBuilder().build();
    }

    public static CreditNoteEntity.CreditNoteEntityBuilder<?, ?> aValidCreditNoteBuilder() {
        return CreditNoteEntity.builder()
                .uuid(UUID.randomUUID())
                .number(NUMBER)
                .issuedAt(LocalDateTime.of(2026, 12, 20, 14, 0))
                .invoiceNumber(InvoiceEntityBuilder.NUMBER)
                .returnUuid(UUID.fromString("66666666-7777-8888-9999-000000000000"))
                .orderUuid(UUID.fromString("11111111-2222-3333-4444-555555555555"))
                .orderDate(LocalDateTime.of(2026, 12, 15, 9, 0))
                .seller(new InvoiceSeller("CyberTech SAS", "SAS au capital de 50 000 €", "12 rue de l'Innovation", "75011",
                        "Paris", "France", "912 345 678", "RCS Paris 912 345 678", "FR74912345678", "facturation@cybertech.local"))
                .buyer(new InvoiceBuyer("Hélène Dupré", "3 avenue des Érables", "69003", "Lyon", "France"))
                .lines(List.of(new InvoiceLine("Lenovo ThinkBook 14 — édition spéciale", 1, new BigDecimal("1000.00"),
                        new BigDecimal("1200.00"), new BigDecimal("20.00"), new BigDecimal("1000.00"), new BigDecimal("1200.00"))))
                .discountAmount(BigDecimal.ZERO)
                .totalExclTax(new BigDecimal("1000.00"))
                .totalVat(new BigDecimal("200.00"))
                .totalInclTax(new BigDecimal("1200.00"))
                .currency("EUR")
                .vatBreakdown(List.of(new VatBreakdownLine(new BigDecimal("20.00"), new BigDecimal("1000.00"),
                        new BigDecimal("200.00"), new BigDecimal("1200.00"))));
    }
}
