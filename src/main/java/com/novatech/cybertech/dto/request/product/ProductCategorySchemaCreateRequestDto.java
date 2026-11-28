package com.novatech.cybertech.dto.request.product;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;

import java.math.BigDecimal;

/**
 * Registers a new product category. {@code jsonSchema} must compile as a valid JSON Schema
 * (checked before persisting — see {@code ProductCategorySchemaServiceImp}). {@code vatRate} is
 * optional: absent means {@code CyberTechAppConstants#DEFAULT_VAT_RATE} (20.00).
 */
public record ProductCategorySchemaCreateRequestDto(
        @NotBlank(message = "categoryKey cannot be blank") String categoryKey,
        @NotBlank(message = "label cannot be blank") String label,
        @NotBlank(message = "jsonSchema cannot be blank") String jsonSchema,
        @Schema(description = "VAT rate (percent, 0 to 100, 2 decimals) of the category's products; 20.00 when absent.", example = "20.00", nullable = true)
        @DecimalMin(value = "0.00", message = "vatRate must be between 0 and 100")
        @DecimalMax(value = "100.00", message = "vatRate must be between 0 and 100")
        @Digits(integer = 3, fraction = 2, message = "vatRate must have at most 2 decimals")
        BigDecimal vatRate
) {
}
