package com.novatech.cybertech.listener;

import com.novatech.cybertech.dto.data.DeliveryConfirmationPayload;
import com.novatech.cybertech.events.OrderDeliveredEvent;
import com.novatech.cybertech.dto.data.NotificationContext;
import com.novatech.cybertech.dto.data.OrderConfirmationPayload;
import com.novatech.cybertech.dto.data.UserContactDto;
import com.novatech.cybertech.entities.enums.CommunicationChanel;
import com.novatech.cybertech.entities.enums.NotificationType;
import com.novatech.cybertech.events.OrderPaymentConfirmedEvent;
import com.novatech.cybertech.dto.data.ReturnEventDto;
import com.novatech.cybertech.dto.data.ReturnNotificationPayload;
import com.novatech.cybertech.events.ReturnApprovedEvent;
import com.novatech.cybertech.events.ReturnEvent;
import com.novatech.cybertech.events.ReturnReceivedEvent;
import com.novatech.cybertech.events.ReturnRefundFailedEvent;
import com.novatech.cybertech.events.ReturnRefundedEvent;
import com.novatech.cybertech.events.ReturnRefusedEvent;
import com.novatech.cybertech.utils.ReturnEventUtils;
import com.novatech.cybertech.events.OrderShippedEvent;
import com.novatech.cybertech.services.core.NotificationRetryableDelivery;
import com.novatech.cybertech.services.core.WebPushDeliveryService;
import com.novatech.cybertech.services.implementation.ShippingConfirmationPayload;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.UUID;

import static com.novatech.cybertech.constants.CyberTechAppConstants.APPLICATION_ASYNC_TASK_EXECUTOR;

/**
 * Web Push is not a user-selectable channel: it is sent in addition to the user's e-mail/SMS
 * channel to every browser the user subscribed. One notification is delivered per browser, so
 * the retry/audit/redrive path handles each browser independently.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebPushNotificationListener {

    private static final String PAYMENT_PUSH_LOG = "Dispatching payment push notification for order {} to {} browser(s)";
    private static final String SHIPPING_PUSH_LOG = "Dispatching shipping push notification for order {} to {} browser(s)";
    private static final String DELIVERY_PUSH_LOG = "Dispatching delivery push notification for order {} to {} browser(s)";
    private static final String RETURN_PUSH_LOG = "Dispatching {} push notification for return {} to {} browser(s)";

    private final NotificationRetryableDelivery retryableDelivery;
    private final WebPushDeliveryService webPushDeliveryService;

    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPaymentConfirmed(final OrderPaymentConfirmedEvent event) {
        final var order = event.getOrderEventDto();
        final List<UUID> subscriptions = activeSubscriptions(order.getUserContactDto());
        if (subscriptions.isEmpty()) {
            return;
        }
        log.info(PAYMENT_PUSH_LOG, order.getOrderUuid(), subscriptions.size());
        final OrderConfirmationPayload payload = OrderConfirmationPayload.builder()
                .orderUuid(order.getOrderUuid())
                .totalAmount(order.getTotalAmount())
                .orderStatus(order.getOrderStatus())
                .userContactDto(order.getUserContactDto())
                .build();
        subscriptions.forEach(subscriptionUuid -> retryableDelivery.deliver(
                NotificationContext.<OrderConfirmationPayload>builder()
                        .payload(payload)
                        .user(order.getUserContactDto())
                        .notificationType(NotificationType.PAYMENT_CONFIRMATION)
                        .communicationChanel(CommunicationChanel.PUSH_NOTIFICATION)
                        .pushSubscriptionUuid(subscriptionUuid)
                        .build()));
    }

    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderShipped(final OrderShippedEvent event) {
        final var order = event.getOrderEventDto();
        final List<UUID> subscriptions = activeSubscriptions(order.getUserContactDto());
        if (subscriptions.isEmpty()) {
            return;
        }
        log.info(SHIPPING_PUSH_LOG, order.getOrderUuid(), subscriptions.size());
        final ShippingConfirmationPayload payload = ShippingConfirmationPayload.builder()
                .orderUuid(order.getOrderUuid())
                .shippingType(order.getShippingType())
                .shippingProvider(order.getShippingProvider())
                .userName(order.getUserContactDto().getName())
                .build();
        subscriptions.forEach(subscriptionUuid -> retryableDelivery.deliver(
                NotificationContext.<ShippingConfirmationPayload>builder()
                        .payload(payload)
                        .user(order.getUserContactDto())
                        .notificationType(NotificationType.SHIPPING_CONFIRMATION)
                        .communicationChanel(CommunicationChanel.PUSH_NOTIFICATION)
                        .pushSubscriptionUuid(subscriptionUuid)
                        .build()));
    }

    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderDelivered(final OrderDeliveredEvent event) {
        final var order = event.getOrderEventDto();
        final List<UUID> subscriptions = activeSubscriptions(order.getUserContactDto());
        if (subscriptions.isEmpty()) {
            return;
        }
        log.info(DELIVERY_PUSH_LOG, order.getOrderUuid(), subscriptions.size());
        final DeliveryConfirmationPayload payload = DeliveryConfirmationPayload.builder()
                .orderUuid(order.getOrderUuid())
                .userName(order.getUserContactDto().getName())
                .loyaltyPoints(event.getLoyaltyPoints())
                .build();
        subscriptions.forEach(subscriptionUuid -> retryableDelivery.deliver(
                NotificationContext.<DeliveryConfirmationPayload>builder()
                        .payload(payload)
                        .user(order.getUserContactDto())
                        .notificationType(NotificationType.DELIVERY_CONFIRMATION)
                        .communicationChanel(CommunicationChanel.PUSH_NOTIFICATION)
                        .pushSubscriptionUuid(subscriptionUuid)
                        .build()));
    }

    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReturnApproved(final ReturnApprovedEvent event) {
        pushReturnNotification(event, NotificationType.RETURN_APPROVED);
    }

    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReturnReceived(final ReturnReceivedEvent event) {
        pushReturnNotification(event, NotificationType.RETURN_RECEIVED);
    }

    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReturnRefused(final ReturnRefusedEvent event) {
        pushReturnNotification(event, NotificationType.RETURN_REFUSED);
    }

    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReturnRefunded(final ReturnRefundedEvent event) {
        pushReturnNotification(event, NotificationType.RETURN_REFUNDED);
    }

    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReturnRefundFailed(final ReturnRefundFailedEvent event) {
        pushReturnNotification(event, NotificationType.RETURN_REFUND_FAILED);
    }

    /** One return notification per subscribed browser of the customer. */
    private void pushReturnNotification(final ReturnEvent event, final NotificationType type) {
        final ReturnEventDto dto = event.getReturnEventDto();
        final List<UUID> subscriptions = activeSubscriptions(dto.getUserContactDto());
        if (subscriptions.isEmpty()) {
            return;
        }
        log.info(RETURN_PUSH_LOG, type, dto.getReturnUuid(), subscriptions.size());
        final ReturnNotificationPayload payload = ReturnEventUtils.toPayload(dto);
        subscriptions.forEach(subscriptionUuid -> retryableDelivery.deliver(
                NotificationContext.<ReturnNotificationPayload>builder()
                        .payload(payload)
                        .user(dto.getUserContactDto())
                        .notificationType(type)
                        .communicationChanel(CommunicationChanel.PUSH_NOTIFICATION)
                        .pushSubscriptionUuid(subscriptionUuid)
                        .build()));
    }

    private List<UUID> activeSubscriptions(final UserContactDto userContact) {
        if (userContact == null || userContact.getKeycloakId() == null || userContact.getKeycloakId().isBlank()) {
            return List.of();
        }
        return webPushDeliveryService.findActiveSubscriptionUuids(userContact.getKeycloakId());
    }
}
