package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.data.AdminAlertDto;
import com.novatech.cybertech.dto.data.EmailDto;
import com.novatech.cybertech.entities.enums.AdminAlertType;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.exceptions.NotificationDeliveryException;
import com.novatech.cybertech.services.core.MailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class AdminAlertServiceImpTest {

    @Mock private MailService mailService;

    @InjectMocks
    private AdminAlertServiceImp service;

    private final AdminAlertDto alert = AdminAlertDto.builder()
            .type(AdminAlertType.RETURN_REFUND_ABANDONED)
            .orderUuid(UUID.randomUUID())
            .returnUuid(UUID.randomUUID())
            .customerEmail("jane@example.com")
            .amount(new BigDecimal("500.00"))
            .attempts(5)
            .error("Stripe unavailable")
            .occurredAt(LocalDateTime.of(2026, 12, 22, 10, 30))
            .build();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "sender", "noreply@cybertech.local");
    }

    @Test
    void eachRecipientGetsTheAlert_withItsTitleInTheSubject() {
        ReflectionTestUtils.setField(service, "recipients", List.of("ops@cybertech.local", " boss@cybertech.local ", ""));

        service.send(alert);

        final ArgumentCaptor<EmailDto> emails = ArgumentCaptor.forClass(EmailDto.class);
        verify(mailService, times(2)).sendEmail(emails.capture());
        assertThat(emails.getAllValues()).extracting(EmailDto::getTo).containsExactly("ops@cybertech.local", "boss@cybertech.local");
        final EmailDto email = emails.getAllValues().get(0);
        assertThat(email.getSubject()).isEqualTo("[Cybertech admin] Action requise : " + AdminAlertType.RETURN_REFUND_ABANDONED.getTitle());
        assertThat(email.getTemplatePath()).isEqualTo(EmailTemplateType.ADMIN_ALERT.getTemplatePath());
        assertThat(email.getFrom()).isEqualTo("noreply@cybertech.local");
        assertThat(email.getTemplateVariables())
                .containsEntry("alertType", "RETURN_REFUND_ABANDONED")
                .containsEntry("alertAction", AdminAlertType.RETURN_REFUND_ABANDONED.getAction())
                .containsEntry("returnId", alert.getReturnUuid())
                .containsEntry("orderId", alert.getOrderUuid())
                .containsEntry("customerEmail", "jane@example.com")
                .containsEntry("amount", new BigDecimal("500.00"))
                .containsEntry("attempts", 5)
                .containsEntry("error", "Stripe unavailable");
    }

    @Test
    void aRecipientThatFails_doesNotStopTheOthers() {
        ReflectionTestUtils.setField(service, "recipients", List.of("down@cybertech.local", "ops@cybertech.local"));
        doThrow(new NotificationDeliveryException("SMTP down"))
                .when(mailService).sendEmail(argThat(email -> email.getTo().equals("down@cybertech.local")));

        service.send(alert);

        verify(mailService).sendEmail(argThat(email -> email.getTo().equals("ops@cybertech.local")));
    }

    @Test
    void noRecipient_nothingSent() {
        ReflectionTestUtils.setField(service, "recipients", List.of());
        service.send(alert);
        ReflectionTestUtils.setField(service, "recipients", null);
        service.send(alert);

        verifyNoInteractions(mailService);
    }

    @Test
    void listener_sendsTheAlertOfTheEvent() {
        final com.novatech.cybertech.services.core.AdminAlertService adminAlertService =
                org.mockito.Mockito.mock(com.novatech.cybertech.services.core.AdminAlertService.class);

        new com.novatech.cybertech.listener.AdminAlertListener(adminAlertService).on(new com.novatech.cybertech.events.AdminAlertEvent(alert));

        verify(adminAlertService).send(alert);
        verify(mailService, times(0)).sendEmail(any());
    }
}
