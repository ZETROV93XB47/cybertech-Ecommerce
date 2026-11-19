package com.novatech.cybertech.listener;

import com.novatech.cybertech.events.OrderDeliveredEvent;
import com.novatech.cybertech.dto.data.DeliveryConfirmationPayload;
import com.novatech.cybertech.dto.data.OrderEventDto;
import com.novatech.cybertech.dto.data.UserContactDto;
import com.novatech.cybertech.entities.enums.CommunicationChanel;
import com.novatech.cybertech.entities.enums.NotificationType;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.entities.enums.ShippingType;
import com.novatech.cybertech.events.OrderPaymentConfirmedEvent;
import com.novatech.cybertech.events.OrderShippedEvent;
import com.novatech.cybertech.services.core.NotificationRetryableDelivery;
import com.novatech.cybertech.services.core.WebPushDeliveryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WebPushNotificationListenerTest {

    private static final UUID ORDER_UUID = UUID.randomUUID();
    private static final String KEYCLOAK_ID = "kc-user";
    private static final UUID FIRST_BROWSER = UUID.randomUUID();
    private static final UUID SECOND_BROWSER = UUID.randomUUID();

    @Mock
    private NotificationRetryableDelivery retryableDelivery;

    @Mock
    private WebPushDeliveryService webPushDeliveryService;

    @InjectMocks
    private WebPushNotificationListener listener;

    @Test
    void paymentConfirmedSendsOnePushPerBrowserSubscription() {
        when(webPushDeliveryService.findActiveSubscriptionUuids(KEYCLOAK_ID))
                .thenReturn(List.of(FIRST_BROWSER, SECOND_BROWSER));
        listener.onPaymentConfirmed(new OrderPaymentConfirmedEvent(OrderEventDto.builder()
                .orderUuid(ORDER_UUID)
                .totalAmount(BigDecimal.TEN)
                .orderStatus(OrderStatus.PAID)
                .userContactDto(userContact())
                .build()));

        final ArgumentCaptor<com.novatech.cybertech.dto.data.NotificationContext> captor =
                ArgumentCaptor.forClass(com.novatech.cybertech.dto.data.NotificationContext.class);
        verify(retryableDelivery, times(2)).deliver(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(com.novatech.cybertech.dto.data.NotificationContext::getPushSubscriptionUuid)
                .containsExactly(FIRST_BROWSER, SECOND_BROWSER);
        assertThat(captor.getAllValues()).allSatisfy(context -> {
            assertThat(context.getNotificationType()).isEqualTo(NotificationType.PAYMENT_CONFIRMATION);
            assertThat(context.getCommunicationChanel()).isEqualTo(CommunicationChanel.PUSH_NOTIFICATION);
            assertThat(context.getUser().getKeycloakId()).isEqualTo(KEYCLOAK_ID);
        });
    }

    @Test
    void shippedOrderSendsPushOnPushChannel() {
        when(webPushDeliveryService.findActiveSubscriptionUuids(KEYCLOAK_ID)).thenReturn(List.of(FIRST_BROWSER));
        listener.onOrderShipped(new OrderShippedEvent(OrderEventDto.builder()
                .orderUuid(ORDER_UUID)
                .orderStatus(OrderStatus.SHIPPED)
                .shippingType(ShippingType.STANDARD)
                .shippingProvider(ShippingProvider.DHL)
                .userContactDto(userContact())
                .build()));

        final ArgumentCaptor<com.novatech.cybertech.dto.data.NotificationContext> captor =
                ArgumentCaptor.forClass(com.novatech.cybertech.dto.data.NotificationContext.class);
        verify(retryableDelivery).deliver(captor.capture());
        assertThat(captor.getValue().getNotificationType()).isEqualTo(NotificationType.SHIPPING_CONFIRMATION);
        assertThat(captor.getValue().getCommunicationChanel()).isEqualTo(CommunicationChanel.PUSH_NOTIFICATION);
        assertThat(captor.getValue().getPushSubscriptionUuid()).isEqualTo(FIRST_BROWSER);
    }

    @Test
    void userWithoutBrowserSubscriptionGetsNoPush() {
        when(webPushDeliveryService.findActiveSubscriptionUuids(KEYCLOAK_ID)).thenReturn(List.of());

        listener.onPaymentConfirmed(new OrderPaymentConfirmedEvent(OrderEventDto.builder()
                .orderUuid(ORDER_UUID)
                .totalAmount(BigDecimal.TEN)
                .userContactDto(userContact())
                .build()));

        verifyNoInteractions(retryableDelivery);
    }

    @Test
    void userWithoutKeycloakIdIsSkippedWithoutQueryingSubscriptions() {
        listener.onOrderShipped(new OrderShippedEvent(OrderEventDto.builder()
                .orderUuid(ORDER_UUID)
                .userContactDto(UserContactDto.builder().email("customer@example.com").build())
                .build()));

        verifyNoInteractions(webPushDeliveryService, retryableDelivery);
    }

    @Test
    void bothEventsAreDeliveredAfterCommit() throws NoSuchMethodException {
        assertAfterCommit("onPaymentConfirmed", OrderPaymentConfirmedEvent.class);
        assertAfterCommit("onOrderShipped", OrderShippedEvent.class);
    }

    private static void assertAfterCommit(final String methodName, final Class<?> eventType) throws NoSuchMethodException {
        final var method = WebPushNotificationListener.class.getMethod(methodName, eventType);
        assertThat(method.getAnnotation(TransactionalEventListener.class).phase())
                .isEqualTo(TransactionPhase.AFTER_COMMIT);
    }

    private static UserContactDto userContact() {
        return UserContactDto.builder()
                .keycloakId(KEYCLOAK_ID)
                .email("customer@example.com")
                .build();
    }

    @Test
    void deliveredOrderSendsOnePushPerBrowserWithThePoints() {
        when(webPushDeliveryService.findActiveSubscriptionUuids(KEYCLOAK_ID)).thenReturn(List.of(FIRST_BROWSER, SECOND_BROWSER));
        listener.onOrderDelivered(new OrderDeliveredEvent(OrderEventDto.builder()
                .orderUuid(ORDER_UUID)
                .orderStatus(OrderStatus.DELIVERED)
                .userContactDto(userContact())
                .build(), 249));

        final ArgumentCaptor<com.novatech.cybertech.dto.data.NotificationContext> captor =
                ArgumentCaptor.forClass(com.novatech.cybertech.dto.data.NotificationContext.class);
        verify(retryableDelivery, times(2)).deliver(captor.capture());
        assertThat(captor.getAllValues()).allSatisfy(context -> {
            assertThat(context.getNotificationType()).isEqualTo(NotificationType.DELIVERY_CONFIRMATION);
            assertThat(context.getCommunicationChanel()).isEqualTo(CommunicationChanel.PUSH_NOTIFICATION);
            final DeliveryConfirmationPayload payload = (DeliveryConfirmationPayload) context.getPayload();
            assertThat(payload.getOrderUuid()).isEqualTo(ORDER_UUID);
            assertThat(payload.getLoyaltyPoints()).isEqualTo(249);
        });
    }

    @Test
    void deliveredEventIsHandledAfterCommit() throws NoSuchMethodException {
        assertAfterCommit("onOrderDelivered", OrderDeliveredEvent.class);
    }
}
