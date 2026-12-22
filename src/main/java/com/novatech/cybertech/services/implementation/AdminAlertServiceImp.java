package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.data.AdminAlertDto;
import com.novatech.cybertech.dto.data.EmailDto;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.services.core.AdminAlertService;
import com.novatech.cybertech.services.core.MailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** See {@link AdminAlertService}. Template {@code email/admin-alert.html}. */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminAlertServiceImp implements AdminAlertService {

    private static final String SUBJECT_SEPARATOR = " : ";
    private static final String TITLE_KEY = "alertTitle";
    private static final String ACTION_KEY = "alertAction";
    private static final String TYPE_KEY = "alertType";
    private static final String ORDER_ID_KEY = "orderId";
    private static final String RETURN_ID_KEY = "returnId";
    private static final String CUSTOMER_EMAIL_KEY = "customerEmail";
    private static final String AMOUNT_KEY = "amount";
    private static final String ATTEMPTS_KEY = "attempts";
    private static final String ERROR_KEY = "error";
    private static final String OCCURRED_AT_KEY = "occurredAt";

    private final MailService mailService;

    @Value("${cybertech.admin.alert.recipients:}")
    private List<String> recipients;

    @Value("${email.sender.address}")
    private String sender;

    @Override
    public void send(final AdminAlertDto alert) {
        final List<String> to = recipients == null ? List.of() : recipients.stream().map(String::strip).filter(r -> !r.isEmpty()).toList();
        if (to.isEmpty()) {
            log.warn("Admin alert {} not e-mailed (no cybertech.admin.alert.recipients): order {}, return {}",
                    alert.getType(), alert.getOrderUuid(), alert.getReturnUuid());
            return;
        }
        final EmailTemplateType template = EmailTemplateType.ADMIN_ALERT;
        final String subject = template.getNotificationSubject().getSubject() + SUBJECT_SEPARATOR + alert.getType().getTitle();
        final Map<String, Object> variables = variablesOf(alert);
        to.forEach(recipient -> {
            try {
                mailService.sendEmail(EmailDto.builder()
                        .from(sender)
                        .to(recipient)
                        .subject(subject)
                        .templatePath(template.getTemplatePath())
                        .templateVariables(variables)
                        .build());
                log.info("Admin alert {} e-mailed to {} (order {}, return {})", alert.getType(), recipient, alert.getOrderUuid(), alert.getReturnUuid());
            } catch (RuntimeException e) {
                log.error("Admin alert {} could not be e-mailed to {} (order {}, return {})", alert.getType(), recipient,
                        alert.getOrderUuid(), alert.getReturnUuid(), e);
            }
        });
    }

    /** A {@link HashMap}: the fields that do not apply to the alert are null. */
    private static Map<String, Object> variablesOf(final AdminAlertDto alert) {
        final Map<String, Object> variables = new HashMap<>();
        variables.put(TYPE_KEY, alert.getType().name());
        variables.put(TITLE_KEY, alert.getType().getTitle());
        variables.put(ACTION_KEY, alert.getType().getAction());
        variables.put(ORDER_ID_KEY, alert.getOrderUuid());
        variables.put(RETURN_ID_KEY, alert.getReturnUuid());
        variables.put(CUSTOMER_EMAIL_KEY, alert.getCustomerEmail());
        variables.put(AMOUNT_KEY, alert.getAmount());
        variables.put(ATTEMPTS_KEY, alert.getAttempts());
        variables.put(ERROR_KEY, alert.getError());
        variables.put(OCCURRED_AT_KEY, alert.getOccurredAt());
        return variables;
    }
}
