package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.annotation.NotificationTypeHandler;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.entities.enums.NotificationType;
import org.springframework.stereotype.Service;

/** The "return approved (label issued)" e-mail ({@code return-approved.html}). */
@Service
@NotificationTypeHandler(NotificationType.RETURN_APPROVED)
public class ReturnApprovedNotification extends ReturnNotification {

    @Override
    protected EmailTemplateType templateType() {
        return EmailTemplateType.RETURN_APPROVED;
    }
}
