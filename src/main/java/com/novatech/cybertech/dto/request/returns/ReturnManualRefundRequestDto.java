package com.novatech.cybertech.dto.request.returns;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Body of the admin {@code POST /api/v1/services/admin/returns/{uuid}/refunded-manually}. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReturnManualRefundRequestDto {

    /** How the customer was refunded outside Stripe (bank transfer reference, refund from the Stripe dashboard...). */
    @NotBlank(message = "Manual refund note cannot be blank")
    @Size(max = 500, message = "Manual refund note must be at most 500 characters")
    private String note;
}
