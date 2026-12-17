package com.novatech.cybertech.services.implementation.support;

import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import com.novatech.cybertech.services.implementation.MailServiceImp;
import com.novatech.cybertech.utils.NotificationVatUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Renders the real {@code templates/email/return-refunded.html}: refund VAT and credit note number. */
class ReturnRefundedEmailTemplateTest {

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

    private static Map<String, Object> variables() {
        final Map<String, Object> variables = new HashMap<>();
        variables.put("userName", "Jane");
        variables.put("orderId", "order-1");
        variables.put("refundAmount", new BigDecimal("600.00"));
        return variables;
    }

    private String render(final Map<String, Object> variables) {
        return templateEngine.process(EmailTemplateType.RETURN_REFUNDED.getTemplatePath(), MailServiceImp.toEmailContext(variables));
    }

    @Test
    @DisplayName("refund excluding VAT, VAT and the credit note number")
    void vatAndCreditNote() {
        final Map<String, Object> variables = NotificationVatUtils.withVat(variables(), new BigDecimal("500.00"), new BigDecimal("100.00"),
                List.of(new VatBreakdownLine(new BigDecimal("20.00"), new BigDecimal("500.00"), new BigDecimal("100.00"), new BigDecimal("600.00"))));
        variables.put("creditNoteNumber", "AV-2026-000007");

        assertThat(render(variables)).contains("Total HT : <span>500,00 €</span>").contains("TVA : <span>100,00 €</span>")
                .contains("L'avoir <strong>AV-2026-000007</strong>");
    }

    @Test
    @DisplayName("store credit: says the amount went to the store credit, not to the card")
    void storeCredit() {
        final Map<String, Object> variables = variables();
        variables.put("storeCredit", true);

        assertThat(render(variables)).contains("crédité sur votre bon d'achat").doesNotContain("moyen de paiement sous quelques jours");
        variables.put("storeCredit", false);
        assertThat(render(variables)).contains("moyen de paiement sous quelques jours").doesNotContain("bon d'achat");
    }

    @Test
    @DisplayName("refund of a return accepted before credit notes existed: no VAT block, no credit note sentence")
    void withoutCreditNote() {
        assertThat(render(variables())).doesNotContain("Total HT").doesNotContain("avoir");
    }
}
