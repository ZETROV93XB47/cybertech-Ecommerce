package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.annotation.NotificationTypeHandler;
import com.novatech.cybertech.services.core.AbstractNotification;
import com.novatech.cybertech.dto.data.DeliveryConfirmationPayload;
import com.novatech.cybertech.dto.data.NotificationContext;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.entities.enums.NotificationType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

/** Template variables of the "order delivered" e-mail ({@code delivery-confirmation.html}). */
@Slf4j
@Service
@NotificationTypeHandler(NotificationType.DELIVERY_CONFIRMATION)
public class DeliveryConfirmationNotification extends AbstractNotification {

    private static final String USER_NAME_KEY = "userName";
    private static final String ORDER_ID_KEY = "orderId";
    private static final String LOYALTY_POINTS_KEY = "loyaltyPoints";

    @Override
    protected void prepareContext(final NotificationContext<?> context) {
        final DeliveryConfirmationPayload payload = (DeliveryConfirmationPayload) context.getPayload();
        context.setSubject(EmailTemplateType.DELIVERY_CONFIRMATION.getNotificationSubject().getSubject());
        context.setTemplatePath(EmailTemplateType.DELIVERY_CONFIRMATION.getTemplatePath());
        context.setTemplateVariables(Map.of(
                USER_NAME_KEY, payload.getUserName(),
                ORDER_ID_KEY, payload.getOrderUuid(),
                LOYALTY_POINTS_KEY, payload.getLoyaltyPoints()
        ));
    }
}
