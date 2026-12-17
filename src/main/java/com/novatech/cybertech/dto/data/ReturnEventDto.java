package com.novatech.cybertech.dto.data;

import com.novatech.cybertech.entities.enums.ShippingProvider;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Snapshot of a product return carried by the return events ({@code events.Return*Event}), taken
 * inside the transaction that changes the return so the AFTER_COMMIT listeners never touch a
 * lazy entity. Built by {@code ReturnEventUtils#toEventDto}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReturnEventDto {
    private UUID returnUuid;
    private UUID orderUuid;
    private String trackingNumber;
    private ShippingProvider carrier;
    private String refusalReason;
    private BigDecimal refundAmount;
    private UserContactDto userContactDto;
}
