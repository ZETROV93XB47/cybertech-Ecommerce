package com.novatech.cybertech.listener;

import com.novatech.cybertech.dto.data.NotificationContext;
import com.novatech.cybertech.dto.data.ReturnEventDto;
import com.novatech.cybertech.dto.data.ReturnNotificationPayload;
import com.novatech.cybertech.dto.data.UserContactDto;
import com.novatech.cybertech.entities.enums.CommunicationChanel;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.entities.enums.NotificationType;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.events.ReturnApprovedEvent;
import com.novatech.cybertech.events.ReturnReceivedEvent;
import com.novatech.cybertech.events.ReturnRefundFailedEvent;
import com.novatech.cybertech.events.ReturnRefundedEvent;
import com.novatech.cybertech.events.ReturnRefusedEvent;
import com.novatech.cybertech.services.core.NotificationRetryableDelivery;
import com.novatech.cybertech.services.core.WebPushDeliveryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The return notifications of {@link NotificationListener} (e-mail / SMS) and {@link WebPushNotificationListener}. */
@ExtendWith(MockitoExtension.class)
class ReturnNotificationListenersTest {

    private static final String KEYCLOAK_ID = "kc-returner";
    private static final UUID RETURN_UUID = UUID.randomUUID();
    private static final UUID ORDER_UUID = UUID.randomUUID();

    @Mock private NotificationRetryableDelivery retryableDelivery;
    @Mock private WebPushDeliveryService webPushDeliveryService;

    private NotificationListener notificationListener;
    private WebPushNotificationListener webPushListener;

    @BeforeEach
    void setUp() {
        notificationListener = new NotificationListener(retryableDelivery);
        webPushListener = new WebPushNotificationListener(retryableDelivery, webPushDeliveryService);
    }

    @Test
    void approved_sendsTrackingAndCarrierOnTheCustomersChannel() {
        notificationListener.on(new ReturnApprovedEvent(dto(CommunicationChanel.SMS)));

        final NotificationContext<?> ctx = delivered();
        assertThat(ctx.getNotificationType()).isEqualTo(NotificationType.RETURN_APPROVED);
        assertThat(ctx.getCommunicationChanel()).isEqualTo(CommunicationChanel.SMS);
        assertThat(ctx.getTemplatePath()).isEqualTo(EmailTemplateType.RETURN_APPROVED.getTemplatePath());
        assertThat(ctx.getSubject()).isEqualTo(EmailTemplateType.RETURN_APPROVED.getNotificationSubject().getSubject());
        assertThat(ctx.getPayload()).isInstanceOfSatisfying(ReturnNotificationPayload.class, payload -> {
            assertThat(payload.getTrackingNumber()).isEqualTo("RET-DHL-0123456789AB");
            assertThat(payload.getCarrier()).isEqualTo("DHL");
            assertThat(payload.getOrderUuid()).isEqualTo(ORDER_UUID);
            assertThat(payload.getUserName()).isEqualTo("Jane");
        });
    }

    @Test
    void received_refused_refunded_useTheirOwnTypeAndTemplate() {
        notificationListener.on(new ReturnReceivedEvent(dto(CommunicationChanel.EMAIL)));
        notificationListener.on(new ReturnRefusedEvent(dto(CommunicationChanel.EMAIL)));
        notificationListener.on(new ReturnRefundedEvent(dto(CommunicationChanel.EMAIL)));

        final ArgumentCaptor<NotificationContext<?>> ctx = captor();
        verify(retryableDelivery, times(3)).deliver(ctx.capture());
        assertThat(ctx.getAllValues()).extracting(NotificationContext::getNotificationType)
                .containsExactly(NotificationType.RETURN_RECEIVED, NotificationType.RETURN_REFUSED, NotificationType.RETURN_REFUNDED);
        assertThat(ctx.getAllValues()).extracting(NotificationContext::getTemplatePath)
                .containsExactly(EmailTemplateType.RETURN_RECEIVED.getTemplatePath(), EmailTemplateType.RETURN_REFUSED.getTemplatePath(),
                        EmailTemplateType.RETURN_REFUNDED.getTemplatePath());
        assertThat(((ReturnNotificationPayload) ctx.getAllValues().get(1).getPayload()).getRefusalReason()).isEqualTo("scratched");
        assertThat(((ReturnNotificationPayload) ctx.getAllValues().get(2).getPayload()).getRefundAmount()).isEqualByComparingTo("45.00");
    }

    @Test
    void refundFailed_emailAndPush_withTheirOwnType() {
        when(webPushDeliveryService.findActiveSubscriptionUuids(KEYCLOAK_ID)).thenReturn(List.of(UUID.randomUUID()));

        notificationListener.on(new ReturnRefundFailedEvent(dto(CommunicationChanel.EMAIL)));
        webPushListener.onReturnRefundFailed(new ReturnRefundFailedEvent(dto(CommunicationChanel.EMAIL)));

        final ArgumentCaptor<NotificationContext<?>> ctx = captor();
        verify(retryableDelivery, times(2)).deliver(ctx.capture());
        assertThat(ctx.getAllValues()).extracting(NotificationContext::getNotificationType)
                .containsExactly(NotificationType.RETURN_REFUND_FAILED, NotificationType.RETURN_REFUND_FAILED);
        assertThat(ctx.getAllValues().get(0).getTemplatePath()).isEqualTo(EmailTemplateType.RETURN_REFUND_FAILED.getTemplatePath());
        assertThat(ctx.getAllValues().get(1).getCommunicationChanel()).isEqualTo(CommunicationChanel.PUSH_NOTIFICATION);
    }

    @Test
    void returnWithoutCustomer_sendsNothing() {
        notificationListener.on(new ReturnApprovedEvent(ReturnEventDto.builder().returnUuid(RETURN_UUID).build()));

        verifyNoInteractions(retryableDelivery);
    }

    @Test
    void push_oneNotificationPerSubscribedBrowser_forEachReturnStep() {
        final UUID firstBrowser = UUID.randomUUID();
        final UUID secondBrowser = UUID.randomUUID();
        when(webPushDeliveryService.findActiveSubscriptionUuids(KEYCLOAK_ID)).thenReturn(List.of(firstBrowser, secondBrowser));

        webPushListener.onReturnApproved(new ReturnApprovedEvent(dto(CommunicationChanel.EMAIL)));
        webPushListener.onReturnReceived(new ReturnReceivedEvent(dto(CommunicationChanel.EMAIL)));
        webPushListener.onReturnRefused(new ReturnRefusedEvent(dto(CommunicationChanel.EMAIL)));
        webPushListener.onReturnRefunded(new ReturnRefundedEvent(dto(CommunicationChanel.EMAIL)));

        final ArgumentCaptor<NotificationContext<?>> ctx = captor();
        verify(retryableDelivery, times(8)).deliver(ctx.capture());
        assertThat(ctx.getAllValues()).allSatisfy(context -> {
            assertThat(context.getCommunicationChanel()).isEqualTo(CommunicationChanel.PUSH_NOTIFICATION);
            assertThat(context.getPayload()).isInstanceOf(ReturnNotificationPayload.class);
        });
        assertThat(ctx.getAllValues()).extracting(NotificationContext::getPushSubscriptionUuid)
                .containsExactly(firstBrowser, secondBrowser, firstBrowser, secondBrowser, firstBrowser, secondBrowser, firstBrowser, secondBrowser);
        assertThat(ctx.getAllValues()).extracting(NotificationContext::getNotificationType)
                .containsExactly(NotificationType.RETURN_APPROVED, NotificationType.RETURN_APPROVED,
                        NotificationType.RETURN_RECEIVED, NotificationType.RETURN_RECEIVED,
                        NotificationType.RETURN_REFUSED, NotificationType.RETURN_REFUSED,
                        NotificationType.RETURN_REFUNDED, NotificationType.RETURN_REFUNDED);
    }

    @Test
    void push_noSubscription_sendsNothing() {
        when(webPushDeliveryService.findActiveSubscriptionUuids(KEYCLOAK_ID)).thenReturn(List.of());

        webPushListener.onReturnRefunded(new ReturnRefundedEvent(dto(CommunicationChanel.EMAIL)));

        verifyNoInteractions(retryableDelivery);
    }

    @Test
    void push_returnWithoutCustomer_sendsNothing() {
        webPushListener.onReturnReceived(new ReturnReceivedEvent(ReturnEventDto.builder().returnUuid(RETURN_UUID).build()));

        verifyNoInteractions(retryableDelivery, webPushDeliveryService);
    }

    private NotificationContext<?> delivered() {
        final ArgumentCaptor<NotificationContext<?>> ctx = captor();
        verify(retryableDelivery).deliver(ctx.capture());
        return ctx.getValue();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ArgumentCaptor<NotificationContext<?>> captor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(NotificationContext.class);
    }

    private static ReturnEventDto dto(final CommunicationChanel channel) {
        return ReturnEventDto.builder()
                .returnUuid(RETURN_UUID)
                .orderUuid(ORDER_UUID)
                .trackingNumber("RET-DHL-0123456789AB")
                .carrier(ShippingProvider.DHL)
                .refusalReason("scratched")
                .refundAmount(new BigDecimal("45.00"))
                .userContactDto(UserContactDto.builder().name("Jane").email("jane@example.com").keycloakId(KEYCLOAK_ID)
                        .defaultCommunicationChanel(channel).build())
                .build();
    }
}
