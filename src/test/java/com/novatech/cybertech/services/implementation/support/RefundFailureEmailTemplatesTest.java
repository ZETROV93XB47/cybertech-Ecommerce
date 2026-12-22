package com.novatech.cybertech.services.implementation.support;

import com.novatech.cybertech.entities.enums.AdminAlertType;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.services.implementation.MailServiceImp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Renders the real {@code return-refund-failed.html} (customer) and {@code admin-alert.html} (admins). */
class RefundFailureEmailTemplatesTest {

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

    private String render(final EmailTemplateType template, final Map<String, Object> variables) {
        return templateEngine.process(template.getTemplatePath(), MailServiceImp.toEmailContext(variables));
    }

    @Test
    @DisplayName("customer: the card amount that did not go through, no store credit line without one")
    void customer_cardRefund() {
        final Map<String, Object> variables = new HashMap<>();
        variables.put("userName", "Jane");
        variables.put("orderId", "order-1");
        variables.put("refundAmount", new BigDecimal("600.00"));

        assertThat(render(EmailTemplateType.RETURN_REFUND_FAILED, variables))
                .contains("Montant non remboursé : <span>600.00</span> €")
                .contains("votre banque l'a refusé")
                .doesNotContain("bon d'achat");
    }

    @Test
    @DisplayName("customer: order paid in part by store credit, only the card part failed")
    void customer_partGivenBackToTheStoreCredit() {
        final Map<String, Object> variables = new HashMap<>();
        variables.put("userName", "Jane");
        variables.put("orderId", "order-1");
        variables.put("refundAmount", new BigDecimal("600.00"));
        variables.put("storeCreditRestoredAmount", new BigDecimal("100.00"));
        variables.put("newRefundAmount", new BigDecimal("500.00"));

        assertThat(render(EmailTemplateType.RETURN_REFUND_FAILED, variables))
                .contains("Montant non remboursé : <span>500.00</span> €")
                .contains("(<span>100.00</span> €)");
    }

    @Test
    @DisplayName("admin: title, details present, action, missing fields left out")
    void admin() {
        final Map<String, Object> variables = new HashMap<>();
        variables.put("alertTitle", AdminAlertType.RETURN_REFUND_FAILED.getTitle());
        variables.put("alertAction", AdminAlertType.RETURN_REFUND_FAILED.getAction());
        variables.put("returnId", "return-1");
        variables.put("orderId", "order-1");
        variables.put("customerEmail", "jane@example.com");
        variables.put("amount", new BigDecimal("500.00"));
        variables.put("error", "expired_or_canceled_card");
        variables.put("occurredAt", LocalDateTime.of(2026, 12, 22, 10, 30));

        assertThat(render(EmailTemplateType.ADMIN_ALERT, variables))
                .contains("échoué après acceptation par Stripe")
                .contains("Retour : <strong>return-1</strong>")
                .contains("Client : <strong>jane@example.com</strong>")
                .contains("<strong>500.00</strong> € TTC")
                .contains("expired_or_canceled_card")
                .contains("22/12/2026 10:30")
                .contains("refunded-manually")
                .doesNotContain("Tentatives");
    }
}
