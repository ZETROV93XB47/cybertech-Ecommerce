package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.annotation.NotificationTypeHandler;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.entities.enums.NotificationType;
import org.springframework.stereotype.Service;

/** The "return refused after inspection" e-mail ({@code return-refused.html}). */
@Service
@NotificationTypeHandler(NotificationType.RETURN_REFUSED)
public class ReturnRefusedNotification extends ReturnNotification {

    @Override
    protected EmailTemplateType templateType() {
        return EmailTemplateType.RETURN_REFUSED;
    }
}
