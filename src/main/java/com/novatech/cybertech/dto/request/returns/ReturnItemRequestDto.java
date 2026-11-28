package com.novatech.cybertech.dto.request.returns;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** Units of one order line to send back. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReturnItemRequestDto {

    @Schema(description = "orderItems[].orderItemUuid of the order response")
    @NotNull(message = "Order item UUID cannot be null")
    private UUID orderItemUuid;

    @NotNull(message = "Quantity cannot be null")
    @Positive(message = "Quantity must be greater than 0")
    private Integer quantity;
}
