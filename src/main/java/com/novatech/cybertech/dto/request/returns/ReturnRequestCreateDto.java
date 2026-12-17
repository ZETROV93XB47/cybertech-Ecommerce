package com.novatech.cybertech.dto.request.returns;

import io.swagger.v3.oas.annotations.media.Schema;
import com.novatech.cybertech.entities.enums.RefundMethod;
import com.novatech.cybertech.entities.enums.ReturnReason;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

/** Body of {@code POST /api/v1/services/returns}. The caller is taken from the JWT. */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class ReturnRequestCreateDto {

    @NotNull(message = "Order UUID cannot be null")
    private UUID orderUuid;

    @Valid
    @NotEmpty(message = "At least one item must be returned")
    @Size(max = 100, message = "At most 100 items per return")
    private List<ReturnItemRequestDto> items;

    @NotNull(message = "Reason cannot be null")
    private ReturnReason reason;

    @Size(max = 1000, message = "Comment must be at most 1000 characters")
    private String comment;

    /**
     * CARD (default when absent) or STORE_CREDIT. Choosing STORE_CREDIT is the customer's express
     * agreement to be refunded otherwise than on the original payment method.
     */
    @Schema(description = "How the refund is paid: CARD (default) or STORE_CREDIT, credited at once and valid 12 months",
            example = "CARD", nullable = true)
    private RefundMethod refundMethod;
}
