package com.novatech.cybertech.services.implementation.support;

import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import com.novatech.cybertech.services.implementation.MailServiceImp;
import com.novatech.cybertech.utils.NotificationVatUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Renders the real order e-mail templates with the VAT block ({@code email/fragments/vat.html}):
 * the handler tests only check the variables, not that the templates read them.
 */
class OrderEmailVatTemplateTest {

    private static final VatBreakdownLine VAT_20 = new VatBreakdownLine(new BigDecimal("20.00"),
            new BigDecimal("1000.00"), new BigDecimal("200.00"), new BigDecimal("1200.00"));
    private static final VatBreakdownLine VAT_5_5 = new VatBreakdownLine(new BigDecimal("5.50"),
            new BigDecimal("100.00"), new BigDecimal("5.50"), new BigDecimal("105.50"));

    private SpringTemplateEngine templateEngine;

    @BeforeEach
    void setUp() {
        final ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        templateEngine = new SpringTemplateEngine();
        templateEngine.setTemplateResolver(resolver);
    }

    private static Map<String, Object> baseVariables() {
        return Map.ofEntries(Map.entry("userName", "Jane"),
                Map.entry("orderId", UUID.fromString("00000000-0000-0000-0000-0000000000aa")),
                Map.entry("amount", new BigDecimal("1305.50")), Map.entry("email", "jane@example.com"),
                Map.entry("orderStatus", "Payée"), Map.entry("title", "Confirmation"),
                Map.entry("themeColor", "#27ae60"), Map.entry("themeBackgroundColor", "#eafaf1"),
                Map.entry("themeBorderColor", "#d5f5e3"), Map.entry("nextStep", "Suite"),
                Map.entry("shippingProvider", "DHL"), Map.entry("shippingType", "EXPRESS"));
    }

    private String render(final EmailTemplateType template, final Map<String, Object> variables) {
        return templateEngine.process(template.getTemplatePath(), MailServiceImp.toEmailContext(variables));
    }

    @ParameterizedTest
    @EnumSource(value = EmailTemplateType.class, names = {"ORDER_CONFIRMATION", "ORDER_UPDATE", "PAYMENT_CONFIRMATION", "SHIPPING_CONFIRMATION"})
    @DisplayName("single rate: total excluding VAT and VAT")
    void singleRate(final EmailTemplateType template) {
        final String html = render(template, NotificationVatUtils.withVat(baseVariables(),
                new BigDecimal("1000.00"), new BigDecimal("200.00"), List.of(VAT_20)));

        assertThat(html).contains("Total HT : <span>1 000,00 €</span>").contains("TVA : <span>200,00 €</span>")
                .doesNotContain("TVA totale");
    }

    @ParameterizedTest
    @EnumSource(value = EmailTemplateType.class, names = {"ORDER_CONFIRMATION", "ORDER_UPDATE", "PAYMENT_CONFIRMATION", "SHIPPING_CONFIRMATION"})
    @DisplayName("several rates: one VAT line per rate, then the total VAT")
    void severalRates(final EmailTemplateType template) {
        final String html = render(template, NotificationVatUtils.withVat(baseVariables(),
                new BigDecimal("1100.00"), new BigDecimal("205.50"), List.of(VAT_20, VAT_5_5)));

        assertThat(html).contains("Total HT : <span>1 100,00 €</span>")
                .contains("TVA <span>20,00 %</span>").contains("<span>200,00 €</span>")
                .contains("TVA <span>5,50 %</span>").contains("<span>5,50 €</span>")
                .contains("TVA totale : <span>205,50 €</span>");
    }

    @ParameterizedTest
    @EnumSource(value = EmailTemplateType.class, names = {"ORDER_CONFIRMATION", "ORDER_UPDATE", "PAYMENT_CONFIRMATION", "SHIPPING_CONFIRMATION"})
    @DisplayName("order without frozen VAT: no VAT block")
    void withoutVat(final EmailTemplateType template) {
        final String html = render(template, NotificationVatUtils.withVat(baseVariables(), null, null, null));

        assertThat(html).doesNotContain("Total HT").doesNotContain("TVA");
    }

    @Test
    @DisplayName("shipping confirmation: total incl. VAT and invoice number when issued")
    void shippingInvoiceNumber() {
        final Map<String, Object> variables = NotificationVatUtils.withVat(baseVariables(), null, null, null);
        variables.put("invoiceNumber", "FA-2026-000009");

        assertThat(render(EmailTemplateType.SHIPPING_CONFIRMATION, variables))
                .contains("Montant total TTC : <span>1 305,50 €</span>")
                .contains("Votre facture <strong>FA-2026-000009</strong>");
    }

    @Test
    @DisplayName("shipping confirmation without invoice: no invoice sentence")
    void shippingWithoutInvoice() {
        assertThat(render(EmailTemplateType.SHIPPING_CONFIRMATION, baseVariables())).doesNotContain("Votre facture");
    }
}
