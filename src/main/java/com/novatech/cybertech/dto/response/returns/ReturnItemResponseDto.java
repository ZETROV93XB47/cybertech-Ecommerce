package com.novatech.cybertech.dto.response.returns;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

/** One line of a return. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReturnItemResponseDto {
    private UUID orderItemUuid;
    private UUID productUuid;
    private String productName;
    private int quantity;
    @Schema(description = "Unit price paid on the order line, VAT included")
    private BigDecimal unitPrice;
}
