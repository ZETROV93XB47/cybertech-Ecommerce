package com.novatech.cybertech.dto.request.returns;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Body of the admin {@code POST /api/v1/services/admin/returns/{uuid}/reject}. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReturnRejectionRequestDto {

    @NotBlank(message = "Rejection reason cannot be blank")
    @Size(max = 500, message = "Rejection reason must be at most 500 characters")
    private String reason;
}
