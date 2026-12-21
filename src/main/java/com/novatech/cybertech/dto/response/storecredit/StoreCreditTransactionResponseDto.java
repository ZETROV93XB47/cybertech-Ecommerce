package com.novatech.cybertech.dto.response.storecredit;

import com.novatech.cybertech.entities.enums.StoreCreditTransactionType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** One line of the store credit history. */
@Builder
public record StoreCreditTransactionResponseDto(
        UUID uuid,
        @Schema(example = "CREDIT") StoreCreditTransactionType type,
        @Schema(description = "French label of type", example = "Bon d'achat d'un retour") String typeLabel,
        @Schema(description = "Signed, VAT included: positive when credited or given back, negative when spent or expired", example = "519.00") BigDecimal amount,
        LocalDateTime occurredAt,
        @Schema(description = "CREDIT only: when the unspent amount expires", nullable = true) LocalDateTime expiresAt,
        @Schema(description = "CREDIT only: amount still unspent", nullable = true) BigDecimal remainingAmount,
        @Schema(description = "CREDIT only: the return refunded as store credit", nullable = true) UUID returnUuid,
        @Schema(description = "USE / RESTORE only: the order the credit was spent on", nullable = true) UUID orderUuid,
        @Schema(nullable = true, example = "Retour remboursé en bon d'achat (avoir AV-2026-000007)") String description
) {
}
