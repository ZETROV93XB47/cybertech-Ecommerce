package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.data.NotificationContext;
import com.novatech.cybertech.dto.data.ReturnNotificationPayload;
import com.novatech.cybertech.entities.enums.EmailTemplateType;
import com.novatech.cybertech.services.core.AbstractNotification;
import com.novatech.cybertech.utils.NotificationVatUtils;

import java.util.HashMap;
import java.util.Map;

/**
 * Template variables shared by the four product-return e-mails ({@code return-*.html}): one
 * subclass per {@code NotificationType} (the strategy map is keyed by type) only says which
 * template it fills. Variables that do not apply to a type are absent (a {@link HashMap}: they
 * may be null, which {@code Map.of} refuses).
 */
public abstract class ReturnNotification extends AbstractNotification {

    private static final String USER_NAME_KEY = "userName";
    private static final String ORDER_ID_KEY = "orderId";
    private static final String RETURN_ID_KEY = "returnId";
    private static final String TRACKING_NUMBER_KEY = "trackingNumber";
    private static final String CARRIER_KEY = "carrier";
    private static final String REFUSAL_REASON_KEY = "refusalReason";
    private static final String REFUND_AMOUNT_KEY = "refundAmount";
    private static final String CREDIT_NOTE_NUMBER_KEY = "creditNoteNumber";
    private static final String STORE_CREDIT_KEY = "storeCredit";
    private static final String STORE_CREDIT_RESTORED_KEY = "storeCreditRestoredAmount";
    private static final String NEW_REFUND_AMOUNT_KEY = "newRefundAmount";

    /** The template (and subject) of this return notification. */
    protected abstract EmailTemplateType templateType();

    @Override
    protected void prepareContext(final NotificationContext<?> context) {
        final ReturnNotificationPayload payload = (ReturnNotificationPayload) context.getPayload();
        context.setSubject(templateType().getNotificationSubject().getSubject());
        context.setTemplatePath(templateType().getTemplatePath());
        final Map<String, Object> variables = new HashMap<>();
        variables.put(USER_NAME_KEY, payload.getUserName());
        variables.put(ORDER_ID_KEY, payload.getOrderUuid());
        variables.put(RETURN_ID_KEY, payload.getReturnUuid());
        variables.put(TRACKING_NUMBER_KEY, payload.getTrackingNumber());
        variables.put(CARRIER_KEY, payload.getCarrier());
        variables.put(REFUSAL_REASON_KEY, payload.getRefusalReason());
        variables.put(REFUND_AMOUNT_KEY, payload.getRefundAmount());
        variables.put(CREDIT_NOTE_NUMBER_KEY, payload.getCreditNoteNumber());
        variables.put(STORE_CREDIT_KEY, payload.isStoreCredit());
        // Lot C2b: the part back to the order's store credit, and the rest (card or new store credit).
        variables.put(STORE_CREDIT_RESTORED_KEY, payload.getStoreCreditRestoredAmount());
        variables.put(NEW_REFUND_AMOUNT_KEY, payload.getStoreCreditRestoredAmount() == null || payload.getRefundAmount() == null ? null
                : payload.getRefundAmount().subtract(payload.getStoreCreditRestoredAmount()));
        context.setTemplateVariables(NotificationVatUtils.withVat(variables, payload.getTotalExclTax(), payload.getTotalVat(),
                payload.getVatBreakdown()));
    }
}
