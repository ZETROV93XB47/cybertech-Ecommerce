package com.novatech.cybertech.entities.enums;

/**
 * Kind of notification. {@code notificationTable.notificationType} is a MySQL ENUM: a new value
 * needs a migration that redefines the column with every value (see
 * {@code 2026-11-30-returns-settlement.sql}).
 */
public enum NotificationType {
    ORDER_CONFIRMATION,
    ORDER_UPDATE,
    SHIPPING_CONFIRMATION,
    PAYMENT_CONFIRMATION,
    /** Daily product-suggestion e-mail (marketing, e-mail only). */
    RECOMMENDATION_DIGEST,
    /** A product the user asked to be alerted about is available again (e-mail + Web Push). */
    STOCK_ALERT,
    /** The order was delivered; its loyalty points are now available (e-mail/SMS + Web Push). */
    DELIVERY_CONFIRMATION,
    /** Return approved: return label (tracking number, carrier) issued (e-mail/SMS + Web Push). */
    RETURN_APPROVED,
    /** The returned parcel reached the warehouse (e-mail/SMS + Web Push). */
    RETURN_RECEIVED,
    /** The inspection refused the return, with its reason (e-mail/SMS + Web Push). */
    RETURN_REFUSED,
    /** Stripe confirmed the refund of the return, with its amount (e-mail/SMS + Web Push). */
    RETURN_REFUNDED,
    /** Stripe accepted the refund of the return, then the bank refused it ({@code refund.failed}) (e-mail/SMS + Web Push). */
    RETURN_REFUND_FAILED
}
