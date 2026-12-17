package com.novatech.cybertech.utils;

import com.novatech.cybertech.entities.CreditNoteEntity;
import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.fixtures.builders.CreditNoteEntityBuilder;
import com.novatech.cybertech.fixtures.builders.InvoiceEntityBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentNumberUtilsTest {

    @Test
    @DisplayName("prefix of the series, year of issue, database id on 6 digits")
    void numberOf() {
        final InvoiceEntity invoice = InvoiceEntityBuilder.aValidInvoiceBuilder().issuedAt(LocalDateTime.of(2027, 1, 2, 3, 4)).build();
        ReflectionTestUtils.setField(invoice, "id", 42L);
        final CreditNoteEntity creditNote = CreditNoteEntityBuilder.aValidCreditNote();
        ReflectionTestUtils.setField(creditNote, "id", 1_234_567L);

        assertThat(DocumentNumberUtils.numberOf(invoice)).isEqualTo("FA-2027-000042");
        assertThat(DocumentNumberUtils.numberOf(creditNote)).isEqualTo("AV-2026-1234567");
    }
}
