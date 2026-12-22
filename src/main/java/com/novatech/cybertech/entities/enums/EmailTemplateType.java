package com.novatech.cybertech.entities.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum EmailTemplateType {

    ORDER_CANCELLATION(NotificationSubject.ORDER_CANCELLATION, "email/order-cancelled"),
    ORDER_PENDING_PAYMENT(NotificationSubject.ORDER_PENDING_PAYMENT, "email/order-pending-payment"),
    ORDER_CONFIRMATION(NotificationSubject.ORDER_CONFIRMATION, "email/order-confirmation"),
    ORDER_UPDATE(NotificationSubject.ORDER_UPDATE, "email/order-update"),
    PAYMENT_CONFIRMATION(NotificationSubject.PAYMENT_CONFIRMATION, "email/payment-confirmation"),
    SHIPPING_CONFIRMATION(NotificationSubject.SHIPPING_CONFIRMATION, "email/shipping-confirmation"),
    RECOMMENDATION_DIGEST(NotificationSubject.RECOMMENDATION_DIGEST, "email/recommendation-digest"),
    STOCK_ALERT(NotificationSubject.STOCK_ALERT, "email/stock-alert"),
    DELIVERY_CONFIRMATION(NotificationSubject.DELIVERY_CONFIRMATION, "email/delivery-confirmation"),
    RETURN_APPROVED(NotificationSubject.RETURN_APPROVED, "email/return-approved"),
    RETURN_RECEIVED(NotificationSubject.RETURN_RECEIVED, "email/return-received"),
    RETURN_REFUSED(NotificationSubject.RETURN_REFUSED, "email/return-refused"),
    RETURN_REFUNDED(NotificationSubject.RETURN_REFUNDED, "email/return-refunded"),
    RETURN_REFUND_FAILED(NotificationSubject.RETURN_REFUND_FAILED, "email/return-refund-failed"),
    ADMIN_ALERT(NotificationSubject.ADMIN_ALERT, "email/admin-alert");

    private final NotificationSubject notificationSubject;
    private final String templatePath;
}