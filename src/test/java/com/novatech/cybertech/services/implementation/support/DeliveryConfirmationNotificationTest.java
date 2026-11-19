package com.novatech.cybertech.services.implementation.support;

import com.novatech.cybertech.dto.data.DeliveryConfirmationPayload;
import com.novatech.cybertech.dto.data.NotificationContext;
import com.novatech.cybertech.dto.data.NotificationPayload;
import com.novatech.cybertech.dto.data.OrderConfirmationPayload;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.entities.enums.NotificationSubject;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.entities.enums.ShippingType;
import com.novatech.cybertech.services.core.NotificationProcessor;
import com.novatech.cybertech.services.implementation.DeliveryConfirmationNotification;
import com.novatech.cybertech.services.implementation.ShippingConfirmationNotification;
import com.novatech.cybertech.services.implementation.ShippingConfirmationPayload;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/** Unit tests for {@link DeliveryConfirmationNotification}: subject, template and variables. */
@ExtendWith(MockitoExtension.class)
class DeliveryConfirmationNotificationTest {

    @Mock
    private NotificationProcessor notificationProcessor;

    private final DeliveryConfirmationNotification notification = new DeliveryConfirmationNotification();

    @Test
    @DisplayName("sets its own subject and template, and the user / order / points variables")
    void populatesTemplateVariables() {
        final UUID orderId = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
        final NotificationContext<DeliveryConfirmationPayload> ctx = NotificationContext.<DeliveryConfirmationPayload>builder()
                .payload(DeliveryConfirmationPayload.builder().orderUuid(orderId).userName("Jane").loyaltyPoints(249).build())
                .build();

        notification.sendNotification(ctx, notificationProcessor);

        assertThat(ctx.getSubject()).isEqualTo(NotificationSubject.DELIVERY_CONFIRMATION.getSubject());
        assertThat(ctx.getTemplatePath()).isEqualTo(EmailTemplateType.DELIVERY_CONFIRMATION.getTemplatePath());
        assertThat(ctx.getTemplateVariables())
                .containsEntry("userName", "Jane")
                .containsEntry("orderId", orderId)
                .containsEntry("loyaltyPoints", 249);
        verify(notificationProcessor).sendMessage(ctx);
        verifyNoMoreInteractions(notificationProcessor);
    }

    @Test
    @DisplayName("wrong payload type: ClassCastException")
    void wrongPayloadTypeThrows() {
        final NotificationContext<ShippingConfirmationPayload> ctx = NotificationContext.<ShippingConfirmationPayload>builder()
                .payload(ShippingConfirmationPayload.builder().orderUuid(UUID.randomUUID()).build())
                .build();

        assertThatThrownBy(() -> notification.sendNotification(ctx, notificationProcessor)).isInstanceOf(ClassCastException.class);
        verifyNoInteractions(notificationProcessor);
    }
}
