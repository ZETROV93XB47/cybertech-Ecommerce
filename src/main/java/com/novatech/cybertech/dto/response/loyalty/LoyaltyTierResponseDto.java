package com.novatech.cybertech.dto.response.loyalty;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;

/** A loyalty reward and the points it costs. */
@Builder
public record LoyaltyTierResponseDto(
        @Schema(example = "PLATINUM") String tierKey,
        @Schema(example = "Platine : -8 % et livraison offerte") String label,
        @Schema(description = "Points needed, and spent when the reward is used", example = "5000") int requiredPoints,
        @Schema(description = "Percentage off the products, or null", example = "8.00", nullable = true) BigDecimal percentage,
        @Schema(description = "Amount off the products (voucher), or null", nullable = true) BigDecimal fixedAmount,
        @Schema(description = "Products subtotal needed to use the reward, or null", nullable = true) BigDecimal minOrderAmount,
        @Schema(description = "Cap of the amount off, or null", nullable = true) BigDecimal maxDiscountAmount,
        boolean freeShipping
) {
}
