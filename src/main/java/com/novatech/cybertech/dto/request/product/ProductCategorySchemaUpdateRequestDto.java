package com.novatech.cybertech.dto.request.product;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;

import java.math.BigDecimal;

/**
 * PATCH payload for the admin product-category-schema endpoint. Every field is optional —
 * {@code null} means "do not change". A non-null {@code jsonSchema} is re-compiled before saving.
 * A new {@code vatRate} applies to orders placed from then on: existing orders keep their rate.
 */
public record ProductCategorySchemaUpdateRequestDto(
        String label,
        String jsonSchema,
        Boolean active,
        @Schema(description = "New VAT rate (percent, 0 to 100, 2 decimals); applies to orders placed from now on.", example = "20.00", nullable = true)
        @DecimalMin(value = "0.00", message = "vatRate must be between 0 and 100")
        @DecimalMax(value = "100.00", message = "vatRate must be between 0 and 100")
        @Digits(integer = 3, fraction = 2, message = "vatRate must have at most 2 decimals")
        BigDecimal vatRate
) {
}
