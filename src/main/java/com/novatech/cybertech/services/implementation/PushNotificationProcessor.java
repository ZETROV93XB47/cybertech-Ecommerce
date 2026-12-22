package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.data.DeliveryConfirmationPayload;
import com.novatech.cybertech.annotation.CommunicationTypeHandler;
import com.novatech.cybertech.dto.data.NotificationContext;
import com.novatech.cybertech.dto.data.OrderConfirmationPayload;
import com.novatech.cybertech.dto.data.ReturnNotificationPayload;
import com.novatech.cybertech.dto.data.StockAlertPayload;
import com.novatech.cybertech.entities.enums.CommunicationChanel;
import com.novatech.cybertech.entities.enums.NotificationType;
import com.novatech.cybertech.exceptions.NoStrategyFoundForProcessingTheRequest;
import com.novatech.cybertech.services.core.NotificationProcessor;
import com.novatech.cybertech.services.core.WebPushDeliveryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

@Component("pushNotificationProcessor")
@CommunicationTypeHandler(CommunicationChanel.PUSH_NOTIFICATION)
@RequiredArgsConstructor
public class PushNotificationProcessor implements NotificationProcessor {

    private static final String PAYMENT_TITLE = "Paiement confirmé";
    private static final String PAYMENT_BODY = "Le paiement de votre commande a été confirmé.";
    private static final String SHIPPING_TITLE = "Commande expédiée";
    private static final String SHIPPING_BODY = "Votre commande a été remise au transporteur.";
    private static final String DELIVERY_TITLE = "Commande livrée";
    private static final String DELIVERY_BODY = "Votre commande a été livrée.";
    private static final String DELIVERY_WITH_POINTS_BODY = "Votre commande a été livrée : %d points de fidélité sont disponibles.";
    private static final String STOCK_ALERT_TITLE = "De nouveau disponible";
    private static final String STOCK_ALERT_BODY = "%s est de nouveau en stock.";
    private static final String RETURN_APPROVED_TITLE = "Retour accepté";
    private static final String RETURN_APPROVED_BODY = "Votre retour est accepté : déposez le colis chez %s, suivi %s.";
    private static final String RETURN_RECEIVED_TITLE = "Colis retour reçu";
    private static final String RETURN_RECEIVED_BODY = "Nous avons reçu votre colis retour, il va être inspecté.";
    private static final String RETURN_REFUSED_TITLE = "Retour refusé";
    private static final String RETURN_REFUSED_BODY = "Votre retour a été refusé après inspection : %s";
    private static final String RETURN_REFUNDED_TITLE = "Retour remboursé";
    private static final String RETURN_REFUNDED_BODY = "Votre retour a été remboursé : %s €.";
    private static final String RETURN_REFUND_FAILED_TITLE = "Remboursement non abouti";
    private static final String RETURN_REFUND_FAILED_BODY = "Votre banque a refusé le remboursement de %s € : nous revenons vers vous pour vous rembourser.";

    private final WebPushDeliveryService webPushDeliveryService;

    @Override
    public void sendMessage(final NotificationContext notificationContext) {
        final String keycloakId = notificationContext.getUser().getKeycloakId();
        if (keycloakId == null || keycloakId.isBlank()) {
            throw new IllegalStateException("Authenticated user identity is required for Web Push delivery");
        }

        final UUID subscriptionUuid = notificationContext.getPushSubscriptionUuid();
        if (subscriptionUuid == null) {
            throw new IllegalStateException("Web Push delivery targets one subscription; none was set on the context");
        }

        // Back-in-stock alert: the notification opens the product page, not an order.
        if (notificationContext.getNotificationType() == NotificationType.STOCK_ALERT) {
            if (!(notificationContext.getPayload() instanceof StockAlertPayload payload)) {
                throw new NoStrategyFoundForProcessingTheRequest("Web Push STOCK_ALERT requires a StockAlertPayload");
            }
            webPushDeliveryService.sendProductToSubscription(keycloakId, subscriptionUuid, STOCK_ALERT_TITLE,
                    STOCK_ALERT_BODY.formatted(payload.getProductName()), payload.getProductUuid());
            return;
        }

        // Product return: the notification opens the order, like the order notifications.
        if (notificationContext.getPayload() instanceof ReturnNotificationPayload payload) {
            final PushText text = returnText(notificationContext.getNotificationType(), payload);
            webPushDeliveryService.sendToSubscription(keycloakId, subscriptionUuid, text.title(), text.body(), payload.getOrderUuid());
            return;
        }

        final UUID orderUuid = extractOrderUuid(notificationContext);
        final String title;
        final String body;
        if (notificationContext.getNotificationType() == NotificationType.PAYMENT_CONFIRMATION) {
            title = PAYMENT_TITLE;
            body = PAYMENT_BODY;
        } else if (notificationContext.getNotificationType() == NotificationType.SHIPPING_CONFIRMATION) {
            title = SHIPPING_TITLE;
            body = SHIPPING_BODY;
        } else if (notificationContext.getNotificationType() == NotificationType.DELIVERY_CONFIRMATION) {
            title = DELIVERY_TITLE;
            body = deliveryBody(notificationContext);
        } else {
            throw new NoStrategyFoundForProcessingTheRequest(
                    "Web Push is not supported for NotificationType=" + notificationContext.getNotificationType());
        }

        webPushDeliveryService.sendToSubscription(keycloakId, subscriptionUuid, title, body, orderUuid);
    }

    /** Title and body of a Web Push notification. */
    private record PushText(String title, String body) {
    }

    /** Title and body of a return notification, one per return step. */
    private static PushText returnText(final NotificationType type, final ReturnNotificationPayload payload) {
        return switch (type) {
            case RETURN_APPROVED -> new PushText(RETURN_APPROVED_TITLE, RETURN_APPROVED_BODY.formatted(payload.getCarrier(), payload.getTrackingNumber()));
            case RETURN_RECEIVED -> new PushText(RETURN_RECEIVED_TITLE, RETURN_RECEIVED_BODY);
            case RETURN_REFUSED -> new PushText(RETURN_REFUSED_TITLE, RETURN_REFUSED_BODY.formatted(payload.getRefusalReason()));
            case RETURN_REFUNDED -> new PushText(RETURN_REFUNDED_TITLE, RETURN_REFUNDED_BODY.formatted(payload.getRefundAmount()));
            case RETURN_REFUND_FAILED -> new PushText(RETURN_REFUND_FAILED_TITLE, RETURN_REFUND_FAILED_BODY.formatted(cardPartOf(payload)));
            case null, default -> throw new NoStrategyFoundForProcessingTheRequest(
                    "Web Push is not supported for NotificationType=" + type + " with a return payload");
        };
    }

    /** What the card should have got back: the refund minus the part given back to the order's store credit. */
    private static BigDecimal cardPartOf(final ReturnNotificationPayload payload) {
        return payload.getRefundAmount() == null || payload.getStoreCreditRestoredAmount() == null
                ? payload.getRefundAmount() : payload.getRefundAmount().subtract(payload.getStoreCreditRestoredAmount());
    }

    private static String deliveryBody(final NotificationContext<?> notificationContext) {
        final int points = notificationContext.getPayload() instanceof DeliveryConfirmationPayload payload ? payload.getLoyaltyPoints() : 0;
        return points > 0 ? DELIVERY_WITH_POINTS_BODY.formatted(points) : DELIVERY_BODY;
    }

    private static UUID extractOrderUuid(final NotificationContext<?> notificationContext) {
        if (notificationContext.getPayload() instanceof OrderConfirmationPayload payload) {
            return payload.getOrderUuid();
        }
        if (notificationContext.getPayload() instanceof ShippingConfirmationPayload payload) {
            return payload.getOrderUuid();
        }
        if (notificationContext.getPayload() instanceof DeliveryConfirmationPayload payload) {
            return payload.getOrderUuid();
        }
        throw new NoStrategyFoundForProcessingTheRequest(
                "Web Push notification payload does not contain an order UUID");
    }
}
