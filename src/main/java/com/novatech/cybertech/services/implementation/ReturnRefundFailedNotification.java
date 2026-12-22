package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.annotation.NotificationTypeHandler;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.entities.enums.NotificationType;
import org.springframework.stereotype.Service;

/** The "refund of your return failed" e-mail ({@code return-refund-failed.html}). */
@Service
@NotificationTypeHandler(NotificationType.RETURN_REFUND_FAILED)
public class ReturnRefundFailedNotification extends ReturnNotification {

    @Override
    protected EmailTemplateType templateType() {
        return EmailTemplateType.RETURN_REFUND_FAILED;
    }
}
