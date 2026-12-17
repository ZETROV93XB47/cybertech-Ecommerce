package com.novatech.cybertech.dto.response.loyalty;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.time.LocalDateTime;
import java.util.List;

/** Loyalty points of the connected user and the rewards they unlock. */
@Builder
public record LoyaltySummaryResponseDto(
        @Schema(description = "Points that can be spent now", example = "1250") int availablePoints,
        @Schema(description = "Points of paid orders not delivered yet", example = "249") int pendingPoints,
        @Schema(description = "Pending points, per order") List<PendingLoyaltyPointsDto> pendingOrders,
        @Schema(description = "Points of the lot that expires first, 0 without available points", example = "300") int nextExpiringPoints,
        @Schema(description = "When those points expire, null without available points", nullable = true) LocalDateTime nextExpirationAt,
        @Schema(description = "Keys of the active tiers the available points unlock") List<String> unlockedTierKeys,
        @Schema(description = "Active tiers, by required points") List<LoyaltyTierResponseDto> tiers
) {
}
