package com.novatech.cybertech.dto.response.product;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Read-side projection of a {@code ProductCategorySchemaEntity}.
 */
@Builder
public record ProductCategorySchemaResponseDto(
        UUID uuid,
        String categoryKey,
        String label,
        String jsonSchema,
        boolean active,
        @Schema(description = "VAT rate (percent) of the category's products, applied to new orders.", example = "20.00")
        BigDecimal vatRate
) {
}
