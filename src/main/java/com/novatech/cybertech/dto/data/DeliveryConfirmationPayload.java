package com.novatech.cybertech.dto.data;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Payload of the "order delivered" notification ({@code DELIVERY_CONFIRMATION}), e-mail / SMS and
 * Web Push. Resolved when the order is delivered, so a redelivery sends the same message.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeliveryConfirmationPayload implements NotificationPayload {

    private UUID orderUuid;
    private String userName;
    /** Loyalty points the delivery made available (0 when the order earned none). */
    private int loyaltyPoints;
}
