package com.novatech.cybertech.services.implementation.support;

import com.novatech.cybertech.annotation.NotificationTypeHandler;
import com.novatech.cybertech.dto.data.NotificationContext;
import com.novatech.cybertech.dto.data.ReturnNotificationPayload;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.entities.enums.NotificationType;
import com.novatech.cybertech.services.core.NotificationProcessor;
import com.novatech.cybertech.services.implementation.ReturnApprovedNotification;
import com.novatech.cybertech.services.implementation.ReturnNotification;
import com.novatech.cybertech.services.implementation.ReturnReceivedNotification;
import com.novatech.cybertech.services.implementation.ReturnRefundFailedNotification;
import com.novatech.cybertech.services.implementation.ReturnRefundedNotification;
import com.novatech.cybertech.services.implementation.ReturnRefusedNotification;
import com.novatech.cybertech.services.implementation.ShippingConfirmationPayload;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** The four product-return e-mails: subject, template, variables and strategy key. */
@ExtendWith(MockitoExtension.class)
class ReturnNotificationTest {

    @Mock
    private NotificationProcessor notificationProcessor;

    static Stream<Arguments> notifications() {
        return Stream.of(
                Arguments.of(new ReturnApprovedNotification(), NotificationType.RETURN_APPROVED, EmailTemplateType.RETURN_APPROVED),
                Arguments.of(new ReturnReceivedNotification(), NotificationType.RETURN_RECEIVED, EmailTemplateType.RETURN_RECEIVED),
                Arguments.of(new ReturnRefusedNotification(), NotificationType.RETURN_REFUSED, EmailTemplateType.RETURN_REFUSED),
                Arguments.of(new ReturnRefundedNotification(), NotificationType.RETURN_REFUNDED, EmailTemplateType.RETURN_REFUNDED),
                Arguments.of(new ReturnRefundFailedNotification(), NotificationType.RETURN_REFUND_FAILED, EmailTemplateType.RETURN_REFUND_FAILED));
    }

    @ParameterizedTest
    @MethodSource("notifications")
    void setsItsSubjectTemplateAndVariables(final ReturnNotification notification, final NotificationType type,
                                            final EmailTemplateType template) {
        final UUID orderUuid = UUID.randomUUID();
        final UUID returnUuid = UUID.randomUUID();
        final NotificationContext<ReturnNotificationPayload> ctx = NotificationContext.<ReturnNotificationPayload>builder()
                .payload(ReturnNotificationPayload.builder().orderUuid(orderUuid).returnUuid(returnUuid).userName("Jane")
                        .trackingNumber("RET-DHL-0123456789AB").carrier("DHL").refundAmount(new BigDecimal("45.00")).build())
                .build();

        notification.sendNotification(ctx, notificationProcessor);

        assertThat(ctx.getSubject()).isEqualTo(template.getNotificationSubject().getSubject());
        assertThat(ctx.getTemplatePath()).isEqualTo(template.getTemplatePath());
        assertThat(ctx.getTemplateVariables())
                .containsEntry("userName", "Jane")
                .containsEntry("orderId", orderUuid)
                .containsEntry("returnId", returnUuid)
                .containsEntry("trackingNumber", "RET-DHL-0123456789AB")
                .containsEntry("carrier", "DHL")
                .containsEntry("refundAmount", new BigDecimal("45.00"))
                .containsEntry("refusalReason", null);
        assertThat(notification.getClass().getAnnotation(NotificationTypeHandler.class).value()).isEqualTo(type);
        verify(notificationProcessor).sendMessage(ctx);
    }

    @Test
    void partGivenBackToTheStoreCredit_andTheRest() {
        final NotificationContext<ReturnNotificationPayload> ctx = NotificationContext.<ReturnNotificationPayload>builder()
                .payload(ReturnNotificationPayload.builder().orderUuid(UUID.randomUUID()).refundAmount(new BigDecimal("500.00"))
                        .storeCreditRestoredAmount(new BigDecimal("270.00")).build())
                .build();

        new ReturnRefundedNotification().sendNotification(ctx, notificationProcessor);

        assertThat(ctx.getTemplateVariables())
                .containsEntry("storeCreditRestoredAmount", new BigDecimal("270.00"))
                .containsEntry("newRefundAmount", new BigDecimal("230.00"));
    }

    @Test
    void withoutStoreCreditGivenBack_noSplit() {
        final NotificationContext<ReturnNotificationPayload> ctx = NotificationContext.<ReturnNotificationPayload>builder()
                .payload(ReturnNotificationPayload.builder().orderUuid(UUID.randomUUID()).refundAmount(new BigDecimal("500.00")).build())
                .build();

        new ReturnRefundedNotification().sendNotification(ctx, notificationProcessor);

        assertThat(ctx.getTemplateVariables()).containsEntry("storeCreditRestoredAmount", null).containsEntry("newRefundAmount", null);
    }

    @Test
    void wrongPayloadType_throws() {
        final NotificationContext<ShippingConfirmationPayload> ctx = NotificationContext.<ShippingConfirmationPayload>builder()
                .payload(ShippingConfirmationPayload.builder().orderUuid(UUID.randomUUID()).build())
                .build();

        assertThatThrownBy(() -> new ReturnRefusedNotification().sendNotification(ctx, notificationProcessor))
                .isInstanceOf(ClassCastException.class);
        verifyNoInteractions(notificationProcessor);
    }
}
