package com.novatech.cybertech.dto.data;

import com.novatech.cybertech.entities.enums.ShippingProvider;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import java.math.BigDecimal;
import java.util.List;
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
    /** VAT of the refund (frozen at the acceptance); null before it. */
    private BigDecimal totalExclTax;
    private BigDecimal totalVat;
    private List<VatBreakdownLine> vatBreakdown;
    /** Credit note issued at the acceptance; null before it. */
    private String creditNoteNumber;
    /** STORE_CREDIT: the refund went to the customer's store credit. */
    private boolean storeCredit;
    /** Part of the refund given back to the store credit the order was paid with (lot C2b); null without. */
    private BigDecimal storeCreditRestoredAmount;
}
