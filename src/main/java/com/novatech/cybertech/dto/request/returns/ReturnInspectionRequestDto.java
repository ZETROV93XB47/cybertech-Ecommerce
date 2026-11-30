package com.novatech.cybertech.dto.request.returns;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.novatech.cybertech.entities.enums.ReturnInspectionDecision;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Body of the admin {@code POST /api/v1/services/admin/returns/{uuid}/inspect}. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReturnInspectionRequestDto {

    @NotNull(message = "Inspection decision is required (ACCEPT or REFUSE)")
    private ReturnInspectionDecision decision;

    @Schema(description = "Required when decision is REFUSE, shown to the customer", types = {"string", "null"})
    @Size(max = 500, message = "Refusal reason must be at most 500 characters")
    private String refusalReason;

    /** A refusal needs its reason; an acceptance ignores it. */
    @JsonIgnore
    @AssertTrue(message = "Refusal reason is required when the decision is REFUSE")
    public boolean isRefusalReasonPresentWhenRefused() {
        return decision != ReturnInspectionDecision.REFUSE || (refusalReason != null && !refusalReason.isBlank());
    }
}
