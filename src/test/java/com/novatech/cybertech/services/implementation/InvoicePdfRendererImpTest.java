package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.fixtures.builders.CreditNoteEntityBuilder;
import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.fixtures.builders.InvoiceEntityBuilder;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.IOException;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real rendering (Thymeleaf + openhtmltopdf + embedded fonts), read back with PDFBox: the
 * mandatory mentions are printed, and the euro sign and the accents survive.
 */
@DisplayName("InvoicePdfRendererImp — renders the frozen invoice as a PDF")
class InvoicePdfRendererImpTest {

    private InvoicePdfRendererImp renderer;

    @BeforeEach
    void setUp() {
        final ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        final SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        renderer = new InvoicePdfRendererImp(engine);
    }

    @Test
    @DisplayName("prints number, dates, seller identifiers, buyer, lines, discount, totals and VAT per rate")
    void printsTheMandatoryMentions() throws IOException {
        final String text = textOf(renderer.render(InvoiceEntityBuilder.aValidInvoice()));

        assertThat(text).contains("Facture FA-2026-000042", "17/12/2026", "15/12/2026",
                "11111111-2222-3333-4444-555555555555");
        assertThat(text).contains("CyberTech SAS", "SIREN 912 345 678", "RCS Paris 912 345 678", "FR74912345678",
                "SAS au capital de 50 000 €");
        assertThat(text).contains("Hélène Dupré", "3 avenue des Érables", "69003 Lyon");
        assertThat(text).contains("Lenovo ThinkBook 14 — édition spéciale", "1 028,80 €", "1 234,56 €", "20,00 %",
                "Livraison DHL STANDARD", "4,58 €");
        assertThat(text).contains("Remise : BLACK_FRIDAY", "- 34,56 €");
        assertThat(text).contains("Total HT", "1 004,58 €", "Total TVA", "200,92 €", "Total TTC", "1 205,50 €");
        assertThat(text).contains("payée par carte bancaire le 15/12/2026");
        assertThat(text).doesNotContain("a posteriori");
    }

    @Test
    @DisplayName("no discount line without discount; late issue is mentioned")
    void optionalMentions() throws IOException {
        final InvoiceEntity invoice = InvoiceEntityBuilder.aValidInvoiceBuilder()
                .discountLabel(null)
                .lateIssue(true)
                .paidAt(null)
                .build();

        final String text = textOf(renderer.render(invoice));

        assertThat(text).doesNotContain("Remise");
        assertThat(text).contains("Facture établie a posteriori.", "Facture acquittée : payée par carte bancaire.");
    }

    @Test
    @DisplayName("paid partly by store credit: full totals, then the store credit part and the card part")
    void storeCreditPayment() throws IOException {
        final String text = textOf(renderer.render(InvoiceEntityBuilder.aValidInvoiceBuilder()
                .paidByStoreCredit(new BigDecimal("500.00")).build()));

        assertThat(text).contains("Total TTC", "1 205,50 €", "Facture acquittée le 15/12/2026.",
                "Payé par bon d'achat : 500,00 €", "Payé par carte bancaire : 705,50 €");
        assertThat(text).doesNotContain("payée par carte bancaire le");
    }

    @Test
    @DisplayName("paid in full by store credit: no card line")
    void storeCreditOnly() throws IOException {
        final String text = textOf(renderer.render(InvoiceEntityBuilder.aValidInvoiceBuilder()
                .paidByStoreCredit(new BigDecimal("1205.50")).build()));

        assertThat(text).contains("Payé par bon d'achat : 1 205,50 €");
        assertThat(text).doesNotContain("Payé par carte bancaire", "payée par carte bancaire");
    }

    @Test
    @DisplayName("output is a PDF document")
    void producesAPdf() {
        final byte[] pdf = renderer.render(InvoiceEntityBuilder.aValidInvoice());

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
    }

    private static String textOf(final byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }

    @Test
    @DisplayName("credit note: its number, the corrected invoice, the return, the refunded lines and totals, no payment note")
    void printsACreditNote() throws IOException {
        final String text = textOf(renderer.render(CreditNoteEntityBuilder.aValidCreditNote()));

        assertThat(text).contains("Avoir AV-2026-000007", "20/12/2026", "Facture d'origine", "FA-2026-000042",
                "66666666-7777-8888-9999-000000000000", "11111111-2222-3333-4444-555555555555");
        assertThat(text).contains("CyberTech SAS", "SIREN 912 345 678", "Hélène Dupré");
        assertThat(text).contains("Lenovo ThinkBook 14 — édition spéciale", "1 000,00 €", "1 200,00 €", "20,00 %");
        assertThat(text).contains("Total TTC remboursé", "Avoir sur la facture FA-2026-000042");
        assertThat(text).doesNotContain("Remise", "acquittée");
    }
}
