package com.novatech.cybertech.dto.data;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import java.math.BigDecimal;
import java.util.List;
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
    /** VAT of the refund (frozen at the acceptance); null before it. */
    private BigDecimal totalExclTax;
    private BigDecimal totalVat;
    private List<VatBreakdownLine> vatBreakdown;
    /** Credit note issued at the acceptance; null before it. */
    private String creditNoteNumber;
    /** STORE_CREDIT: the refund went to the customer's store credit (false in payloads written before it existed). */
    private boolean storeCredit;
    /** Part of the refund given back to the store credit the order was paid with (lot C2b); null without. */
    private BigDecimal storeCreditRestoredAmount;
}
