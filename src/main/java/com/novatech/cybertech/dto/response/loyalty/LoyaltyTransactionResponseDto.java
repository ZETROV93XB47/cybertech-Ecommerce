package com.novatech.cybertech.dto.response.loyalty;

import com.novatech.cybertech.entities.enums.LoyaltyTransactionType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.time.LocalDateTime;
import java.util.UUID;

/** One line of the points history. */
@Builder
public record LoyaltyTransactionResponseDto(
        UUID uuid,
        @Schema(example = "EARN") LoyaltyTransactionType type,
        @Schema(description = "Signed: positive when points are added, negative when spent, expired or taken back by a return", example = "249") int points,
        LocalDateTime occurredAt,
        @Schema(description = "EARN only: when the unspent points of this purchase expire", nullable = true) LocalDateTime expiresAt,
        @Schema(description = "EARN only: points of this purchase still unspent", nullable = true) Integer remainingPoints,
        @Schema(description = "Order that earned, spent, got back or returned the points; null for an expiry", nullable = true) UUID orderUuid,
        @Schema(description = "REDEEM / REDEEM_CANCELED: the tier used", nullable = true) String tierKey,
        @Schema(description = "RETURN: points due, points removed and the shortfall when the balance was too low", nullable = true,
                example = "Retour 0190a1b2-...: 120 point(s) à retirer, 80 retiré(s), 40 non retiré(s) (solde insuffisant)") String description
) {
}
