package com.novatech.cybertech.dto.response.returns;

import com.novatech.cybertech.entities.enums.RefundMethod;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** An accepted return whose card refund Stripe has not accepted yet, after at least one failed request (admin follow-up). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReturnRefundFailureResponseDto {

    private UUID returnUuid;
    private UUID orderUuid;
    @Schema(description = "Customer's e-mail, to contact them", example = "jane@example.com", types = {"string", "null"})
    private String customerEmail;
    private RefundMethod refundMethod;
    @Schema(description = "Whole refund of the return, VAT included", example = "519.00")
    private BigDecimal refundAmount;
    @Schema(description = "Part still to refund on the card (refundAmount minus the part given back to the order's store credit "
            + "and what Stripe already accepted)", example = "489.00")
    private BigDecimal outstandingCardRefund;
    @Schema(description = "Failed refund requests so far", example = "5")
    private int refundAttempts;
    @Schema(description = "cybertech.returns.refund-max-attempts: no automatic retry once refundAttempts reaches it", example = "5")
    private int maxAttempts;
    @Schema(description = "The automatic retries gave up: retry it (retry-refund) or settle it by hand (refunded-manually)")
    private boolean abandoned;
    @Schema(description = "Last error of the payment processor", types = {"string", "null"})
    private String refundLastError;
    private LocalDateTime acceptedAt;
}
