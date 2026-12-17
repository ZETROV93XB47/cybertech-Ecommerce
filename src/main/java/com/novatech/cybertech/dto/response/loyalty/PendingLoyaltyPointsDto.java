package com.novatech.cybertech.dto.response.loyalty;

import com.novatech.cybertech.entities.enums.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.util.UUID;

/** Points of a paid order not delivered yet: shown as pending, available once delivered. */
@Builder
public record PendingLoyaltyPointsDto(
        UUID orderUuid,
        @Schema(example = "SHIPPED") OrderStatus orderStatus,
        @Schema(example = "249") int points
) {
}
