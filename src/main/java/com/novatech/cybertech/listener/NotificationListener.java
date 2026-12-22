package com.novatech.cybertech.listener;

import com.novatech.cybertech.dto.data.DeliveryConfirmationPayload;
import com.novatech.cybertech.events.OrderDeliveredEvent;
import com.novatech.cybertech.entities.enums.NotificationType;
import com.novatech.cybertech.dispatcher.NotificationDispatcher;
import com.novatech.cybertech.dto.data.NotificationContext;
import com.novatech.cybertech.dto.data.OrderConfirmationPayload;
import com.novatech.cybertech.entities.NotificationEntity;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.entities.enums.NotificationSubject;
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
import com.novatech.cybertech.services.core.NotificationRetryableDelivery;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import static com.novatech.cybertech.constants.CyberTechAppConstants.APPLICATION_ASYNC_TASK_EXECUTOR;
import static com.novatech.cybertech.entities.enums.NotificationType.PAYMENT_CONFIRMATION;

/**
 * Sends the payment-confirmation notification on {@link OrderPaymentConfirmedEvent}, through the
 * {@link NotificationRetryableDelivery} for the user's preferred communication channel, which in
 * turn calls the {@link NotificationDispatcher}. (The shipping confirmation is sent by
 * {@code ShipAllPaidOrdersTasklet}, the only shipping path.)
 *
 * <p><b>Phase 2 hardening:</b> retries are now Resilience4j-driven. The
 * hand-rolled three-attempt {@code for} loop and the SENT/FAILED audit-row
 * branches that lived inline have been collapsed into a single
 * {@link NotificationRetryableDelivery#deliver(NotificationContext)} call. The
 * retry policy lives under the {@code notificationDispatch} instance in
 * {@code application.properties} (see {@code resilience4j.retry.instances.notificationDispatch.*}
 * — the cap is exposed via {@code cybertech.notification.dispatch.max-attempts}
 * for operator-friendly tuning).
 *
 * <p>Retry contract: dispatch is attempted up to
 * {@code cybertech.notification.dispatch.max-attempts} times with exponential
 * backoff on {@link com.novatech.cybertech.exceptions.NotificationDeliveryException}.
 * Programmer-error
 * ({@link com.novatech.cybertech.exceptions.NoStrategyFoundForProcessingTheRequest})
 * is on the {@code ignore-exceptions} allowlist and fails fast. The persisted
 * {@link NotificationEntity} reflects the final outcome — {@code SENT} on a
 * successful attempt, {@code PENDING_RETRY} when the in-process budget is
 * exhausted (Phase 3's batch tasklet then redrives the row; only that tasklet
 * may write terminal {@code FAILED}).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationListener {

    private final NotificationRetryableDelivery retryableDelivery;

    /**
     * Sends the payment-confirmation notification once the {@code payment_intent.succeeded} webhook
     * has moved the order to {@code PAID}. The order-confirmation email sent at {@code placeOrder}
     * usually still says "payment pending", since Stripe confirms asynchronously.
     *
     * <p>WHY {@link TransactionalEventListener} with {@link TransactionPhase#AFTER_COMMIT}: the
     * user must not be told the payment is confirmed before the PAID status is durably persisted.
     */
    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(final OrderPaymentConfirmedEvent orderPaymentConfirmedEvent) {
        final var dto = orderPaymentConfirmedEvent.getOrderEventDto();
        log.info("Received OrderPaymentConfirmedEvent for order {}", dto.getOrderUuid());

        final NotificationContext<OrderConfirmationPayload> notificationContext = NotificationContext.<OrderConfirmationPayload>builder()
                .payload(OrderConfirmationPayload.builder()
                        .orderUuid(dto.getOrderUuid())
                        .totalAmount(dto.getTotalAmount())
                        .orderStatus(dto.getOrderStatus())
                        .userContactDto(dto.getUserContactDto())
                        .totalExclTax(dto.getTotalExclTax())
                        .totalVat(dto.getTotalVat())
                        .vatBreakdown(dto.getVatBreakdown())
                        .build())
                .subject(NotificationSubject.PAYMENT_CONFIRMATION.getSubject())
                .user(dto.getUserContactDto())
                .templatePath(EmailTemplateType.PAYMENT_CONFIRMATION.getTemplatePath())
                .notificationType(PAYMENT_CONFIRMATION)
                .communicationChanel(dto.getUserContactDto().getDefaultCommunicationChanel())
                .build();

        retryableDelivery.deliver(notificationContext);
    }

    /**
     * Sends the "order delivered" notification on the user's channel once DELIVERED and the
     * loyalty points credit are committed (DeliverShippedOrdersTasklet), with the points earned.
     */
    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(final OrderDeliveredEvent orderDeliveredEvent) {
        final var dto = orderDeliveredEvent.getOrderEventDto();
        log.info("Received OrderDeliveredEvent for order {}", dto.getOrderUuid());
        retryableDelivery.deliver(NotificationContext.<DeliveryConfirmationPayload>builder()
                .payload(DeliveryConfirmationPayload.builder()
                        .orderUuid(dto.getOrderUuid())
                        .userName(dto.getUserContactDto().getName())
                        .loyaltyPoints(orderDeliveredEvent.getLoyaltyPoints())
                        .build())
                .subject(NotificationSubject.DELIVERY_CONFIRMATION.getSubject())
                .user(dto.getUserContactDto())
                .templatePath(EmailTemplateType.DELIVERY_CONFIRMATION.getTemplatePath())
                .notificationType(NotificationType.DELIVERY_CONFIRMATION)
                .communicationChanel(dto.getUserContactDto().getDefaultCommunicationChanel())
                .build());
    }

    /** Return approved (withdrawal at request time or admin approval): tracking number and carrier. */
    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(final ReturnApprovedEvent event) {
        deliverReturnNotification(event, NotificationType.RETURN_APPROVED, EmailTemplateType.RETURN_APPROVED);
    }

    /** The returned parcel reached the warehouse. */
    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(final ReturnReceivedEvent event) {
        deliverReturnNotification(event, NotificationType.RETURN_RECEIVED, EmailTemplateType.RETURN_RECEIVED);
    }

    /** The inspection refused the return, with its reason. */
    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(final ReturnRefusedEvent event) {
        deliverReturnNotification(event, NotificationType.RETURN_REFUSED, EmailTemplateType.RETURN_REFUSED);
    }

    /** Stripe confirmed the refund of the return, with its amount. */
    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(final ReturnRefundedEvent event) {
        deliverReturnNotification(event, NotificationType.RETURN_REFUNDED, EmailTemplateType.RETURN_REFUNDED);
    }

    /** The bank refused the refund Stripe had accepted: the customer is told we will refund them otherwise. */
    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(final ReturnRefundFailedEvent event) {
        deliverReturnNotification(event, NotificationType.RETURN_REFUND_FAILED, EmailTemplateType.RETURN_REFUND_FAILED);
    }

    /** One return notification on the customer's channel (e-mail or SMS). */
    private void deliverReturnNotification(final ReturnEvent event, final NotificationType type, final EmailTemplateType template) {
        final ReturnEventDto dto = event.getReturnEventDto();
        if (dto.getUserContactDto() == null) {
            return;
        }
        log.info("Received {} for return {} (order {})", event.getClass().getSimpleName(), dto.getReturnUuid(), dto.getOrderUuid());
        retryableDelivery.deliver(NotificationContext.<ReturnNotificationPayload>builder()
                .payload(ReturnEventUtils.toPayload(dto))
                .subject(template.getNotificationSubject().getSubject())
                .user(dto.getUserContactDto())
                .templatePath(template.getTemplatePath())
                .notificationType(type)
                .communicationChanel(dto.getUserContactDto().getDefaultCommunicationChanel())
                .build());
    }
}
