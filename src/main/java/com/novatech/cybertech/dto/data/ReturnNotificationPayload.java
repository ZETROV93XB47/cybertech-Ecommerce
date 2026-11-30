package com.novatech.cybertech.dto.data;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Payload of the four product-return notifications ({@code RETURN_APPROVED}, {@code RETURN_RECEIVED},
 * {@code RETURN_REFUSED}, {@code RETURN_REFUNDED}), e-mail / SMS and Web Push. Resolved when the
 * return changes, so a redelivery sends the same message. Fields that do not apply to a type are null.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReturnNotificationPayload implements NotificationPayload {

    private UUID returnUuid;
    private UUID orderUuid;
    private String userName;
    /** RETURN_APPROVED: the return label. */
    private String trackingNumber;
    /** RETURN_APPROVED: the carrier of the return (enum name, e.g. DHL). */
    private String carrier;
    /** RETURN_REFUSED: why the inspection refused it. */
    private String refusalReason;
    /** RETURN_REFUNDED: amount refunded, VAT included. */
    private BigDecimal refundAmount;
}
