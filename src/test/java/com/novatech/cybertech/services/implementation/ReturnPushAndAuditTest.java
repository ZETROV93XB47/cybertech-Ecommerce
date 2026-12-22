package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.data.NotificationContext;
import com.novatech.cybertech.dto.data.NotificationRedrivePayload;
import com.novatech.cybertech.dto.data.ReturnNotificationPayload;
import com.novatech.cybertech.dto.data.UserContactDto;
import com.novatech.cybertech.entities.NotificationEntity;
import com.novatech.cybertech.entities.enums.CommunicationChanel;
import com.novatech.cybertech.entities.enums.NotificationStatus;
import com.novatech.cybertech.entities.enums.NotificationType;
import com.novatech.cybertech.exceptions.NoStrategyFoundForProcessingTheRequest;
import com.novatech.cybertech.repositories.NotificationRepository;
import com.novatech.cybertech.services.core.WebPushDeliveryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Return notifications through Web Push ({@link PushNotificationProcessor}) and the audit row ({@link NotificationOutcomeRecorder}). */
@ExtendWith(MockitoExtension.class)
class ReturnPushAndAuditTest {

    private static final String USER_ID = "kc-user";
    private static final UUID ORDER_UUID = UUID.randomUUID();
    private static final UUID SUBSCRIPTION_UUID = UUID.randomUUID();

    @Mock private WebPushDeliveryService deliveryService;
    @Mock private NotificationRepository notificationRepository;

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "RETURN_APPROVED|Retour accepté|Votre retour est accepté : déposez le colis chez DHL, suivi RET-DHL-0123456789AB.",
            "RETURN_RECEIVED|Colis retour reçu|Nous avons reçu votre colis retour, il va être inspecté.",
            "RETURN_REFUSED|Retour refusé|Votre retour a été refusé après inspection : scratched",
            "RETURN_REFUNDED|Retour remboursé|Votre retour a été remboursé : 45.00 €.",
            "RETURN_REFUND_FAILED|Remboursement non abouti|Votre banque a refusé le remboursement de 45.00 € : nous revenons vers vous pour vous rembourser."
    })
    void push_textPerReturnStep_opensTheOrder(final NotificationType type, final String title, final String body) {
        new PushNotificationProcessor(deliveryService).sendMessage(context(type));

        verify(deliveryService).sendToSubscription(USER_ID, SUBSCRIPTION_UUID, title, body, ORDER_UUID);
    }

    @Test
    void push_returnPayloadWithAnotherType_isRefused() {
        assertThatThrownBy(() -> new PushNotificationProcessor(deliveryService).sendMessage(context(NotificationType.ORDER_UPDATE)))
                .isInstanceOf(NoStrategyFoundForProcessingTheRequest.class);
        verifyNoInteractions(deliveryService);
    }

    @Test
    void audit_recordsTheOrderOfTheReturn_andARedrivablePayload() {
        final ObjectMapper objectMapper = JsonMapper.builder().build();
        when(notificationRepository.save(any(NotificationEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        final NotificationEntity row = new NotificationOutcomeRecorder(notificationRepository, objectMapper)
                .recordOutcome(context(NotificationType.RETURN_REFUNDED), NotificationStatus.SENT, 0, null);

        assertThat(row.getOrderUuid()).isEqualTo(ORDER_UUID);
        assertThat(row.getNotificationType()).isEqualTo(NotificationType.RETURN_REFUNDED);
        final NotificationRedrivePayload redrive = objectMapper.readValue(row.getPayload(), NotificationRedrivePayload.class);
        assertThat(redrive.getPayload()).isInstanceOfSatisfying(ReturnNotificationPayload.class,
                payload -> assertThat(payload.getRefundAmount()).isEqualByComparingTo("45.00"));
    }

    private static NotificationContext<ReturnNotificationPayload> context(final NotificationType type) {
        return NotificationContext.<ReturnNotificationPayload>builder()
                .user(UserContactDto.builder().keycloakId(USER_ID).email("jane@example.com")
                        .defaultCommunicationChanel(CommunicationChanel.EMAIL).build())
                .notificationType(type)
                .communicationChanel(CommunicationChanel.PUSH_NOTIFICATION)
                .pushSubscriptionUuid(SUBSCRIPTION_UUID)
                .payload(ReturnNotificationPayload.builder().orderUuid(ORDER_UUID).returnUuid(UUID.randomUUID())
                        .trackingNumber("RET-DHL-0123456789AB").carrier("DHL").refusalReason("scratched")
                        .refundAmount(new BigDecimal("45.00")).build())
                .build();
    }
}
