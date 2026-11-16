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
        @Schema(description = "Signed: positive when points are added, negative when spent or expired", example = "249") int points,
        LocalDateTime occurredAt,
        @Schema(description = "EARN only: when the unspent points of this purchase expire", nullable = true) LocalDateTime expiresAt,
        @Schema(description = "EARN only: points of this purchase still unspent", nullable = true) Integer remainingPoints,
        @Schema(description = "Order that earned, spent or got back the points; null for an expiry", nullable = true) UUID orderUuid,
        @Schema(description = "REDEEM / REDEEM_CANCELED: the tier used", nullable = true) String tierKey
) {
}
