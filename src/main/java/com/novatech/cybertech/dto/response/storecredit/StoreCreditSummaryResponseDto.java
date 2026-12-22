package com.novatech.cybertech.dto.response.storecredit;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Store credit balance of the connected user ({@code GET /store-credit/me}). */
@Builder
public record StoreCreditSummaryResponseDto(
        @Schema(description = "Usable amount, VAT included; 0 for a user who never got store credit", example = "519.00") BigDecimal balance,
        @Schema(example = "EUR") String currency,
        @Schema(description = "Amount that expires first; null when the balance is 0", example = "519.00", nullable = true) BigDecimal nextExpiringAmount,
        @Schema(description = "When nextExpiringAmount expires; null when the balance is 0", nullable = true) LocalDateTime nextExpiryAt
) {
}
