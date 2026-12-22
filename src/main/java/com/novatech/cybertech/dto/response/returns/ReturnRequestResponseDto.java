package com.novatech.cybertech.dto.response.returns;

import com.novatech.cybertech.entities.enums.RefundMethod;
import com.novatech.cybertech.dto.response.order.VatBreakdownDto;
import com.novatech.cybertech.entities.enums.ReturnReason;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** A product return, for its customer and for the admins. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReturnRequestResponseDto {
    private UUID uuid;
    private UUID orderUuid;
    private ReturnStatus status;
    @Schema(description = "French label of status", example = "Accepté, en attente du colis")
    private String statusLabel;
    private ReturnReason reason;
    @Schema(description = "French label of reason", example = "Droit de rétractation")
    private String reasonLabel;
    @Schema(types = {"string", "null"})
    private String comment;
    private List<ReturnItemResponseDto> items;
    @Schema(description = "Return label, set once approved", example = "RET-DHL-1A2B3C4D5E6F", types = {"string", "null"})
    private String trackingNumber;
    @Schema(description = "Carrier of the return: the one that delivered the order")
    private ShippingProvider carrier;
    private LocalDateTime requestedAt;
    @Schema(types = {"string", "null"})
    private LocalDateTime approvedAt;
    @Schema(types = {"string", "null"})
    private LocalDateTime rejectedAt;
    @Schema(types = {"string", "null"})
    private String rejectionReason;
    @Schema(types = {"string", "null"})
    private LocalDateTime receivedAt;
    @Schema(description = "End of the inspection (accepted or refused)", types = {"string", "null"})
    private LocalDateTime inspectedAt;
    @Schema(description = "Inspection passed: refund computed and requested", types = {"string", "null"})
    private LocalDateTime acceptedAt;
    @Schema(description = "REFUSED_AFTER_INSPECTION: why, shown to the customer", types = {"string", "null"})
    private String refusalReason;
    @Schema(description = "Amount refunded, VAT and refundShippingAmount included; set once ACCEPTED", example = "519.00", types = {"number", "null"})
    private BigDecimal refundAmount;
    @Schema(description = "Part of refundAmount refunding the order's shipping: only when every unit of the order is returned, 0 otherwise",
            example = "0.00", types = {"number", "null"})
    private BigDecimal refundShippingAmount;
    @Schema(description = "Part of refundAmount given back to the store credit the order was paid with (original lots and expiry dates); "
            + "the rest is refunded on the card, or credited as new store credit for a STORE_CREDIT return. Null or 0 without",
            example = "30.00", types = {"number", "null"})
    private BigDecimal storeCreditRestoredAmount;
    @Schema(description = "This return completes the return of every unit of the order (shipping refunded, order RETURNED once refunded)")
    private boolean totalReturn;
    @Schema(description = "VAT of refundAmount per rate (frozen line rates, shipping at the main rate), highest rate first; null before ACCEPTED",
            nullable = true)
    private List<VatBreakdownDto> vatBreakdown;
    @Schema(description = "The refund was settled by hand by an admin, outside Stripe, after the automatic retries gave up")
    private boolean refundedManually;
    @Schema(description = "Stripe confirmed the refund", types = {"string", "null"})
    private LocalDateTime refundedAt;
    @Schema(description = "Credit note issued at the acceptance (GET /credit-notes/{uuid}/pdf); null before ACCEPTED", nullable = true)
    private UUID creditNoteUuid;
    @Schema(description = "Number of the credit note; null before ACCEPTED", example = "AV-2026-000001", nullable = true)
    private String creditNoteNumber;
    @Schema(description = "How the refund is paid: CARD (Stripe, REFUNDED once Stripe confirms) or STORE_CREDIT (credited and REFUNDED at the acceptance)")
    private RefundMethod refundMethod;
}
