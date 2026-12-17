package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.annotation.NotificationTypeHandler;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.entities.enums.NotificationType;
import org.springframework.stereotype.Service;

/** The "returned parcel received" e-mail ({@code return-received.html}). */
@Service
@NotificationTypeHandler(NotificationType.RETURN_RECEIVED)
public class ReturnReceivedNotification extends ReturnNotification {

    @Override
    protected EmailTemplateType templateType() {
        return EmailTemplateType.RETURN_RECEIVED;
    }
}
