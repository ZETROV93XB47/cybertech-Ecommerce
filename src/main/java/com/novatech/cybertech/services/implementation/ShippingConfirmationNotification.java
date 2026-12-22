package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.annotation.NotificationTypeHandler;
import com.novatech.cybertech.dto.data.NotificationContext;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.entities.enums.NotificationSubject;
import com.novatech.cybertech.entities.enums.NotificationType;
import com.novatech.cybertech.services.core.AbstractNotification;
import com.novatech.cybertech.utils.NotificationVatUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

@Slf4j
@Service
@NotificationTypeHandler(NotificationType.SHIPPING_CONFIRMATION)
public class ShippingConfirmationNotification extends AbstractNotification {

    private static final String USER_NAME_KEY = "userName";
    private static final String ORDER_ID_KEY = "orderId";
    private static final String SHIPPING_PROVIDER_KEY = "shippingProvider";
    private static final String SHIPPING_TYPE_KEY = "shippingType";
    private static final String AMOUNT_KEY = "amount";
    private static final String INVOICE_NUMBER_KEY = "invoiceNumber";

    @Override
    protected void prepareContext(final NotificationContext<?> context) {
        final ShippingConfirmationPayload payload = (ShippingConfirmationPayload) context.getPayload();
        // Set here, like OrderConfirmationNotification does: the handler owns its email format. It
        // used to rely on NotificationListener filling them in — ShipAllPaidOrdersTasklet never did,
        // so every shipping confirmation sent by the batch had no template and was never delivered.
        context.setSubject(NotificationSubject.SHIPPING_CONFIRMATION.getSubject());
        context.setTemplatePath(EmailTemplateType.SHIPPING_CONFIRMATION.getTemplatePath());
        final Map<String, Object> variables = NotificationVatUtils.withVat(Map.of(
                USER_NAME_KEY, payload.getUserName(),
                ORDER_ID_KEY, payload.getOrderUuid(),
                SHIPPING_PROVIDER_KEY, payload.getShippingProvider(),
                SHIPPING_TYPE_KEY, payload.getShippingType()
        ), payload.getTotalExclTax(), payload.getTotalVat(), payload.getVatBreakdown());
        // Optional: absent from payloads written before invoices existed (redelivered later).
        if (payload.getTotalAmount() != null) {
            variables.put(AMOUNT_KEY, payload.getTotalAmount());
        }
        if (payload.getInvoiceNumber() != null) {
            variables.put(INVOICE_NUMBER_KEY, payload.getInvoiceNumber());
        }
        context.setTemplateVariables(variables);
    }
}
