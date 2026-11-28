package com.novatech.cybertech.dto.response.returns;

import com.novatech.cybertech.entities.enums.ReturnReason;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** A product return, for its customer and for the admins. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReturnRequestResponseDto {
    private UUID uuid;
    private UUID orderUuid;
    private ReturnStatus status;
    @Schema(description = "French label of status", example = "Accepté, en attente du colis")
    private String statusLabel;
    private ReturnReason reason;
    @Schema(description = "French label of reason", example = "Droit de rétractation")
    private String reasonLabel;
    @Schema(types = {"string", "null"})
    private String comment;
    private List<ReturnItemResponseDto> items;
    @Schema(description = "Return label, set once approved", example = "RET-DHL-1A2B3C4D5E6F", types = {"string", "null"})
    private String trackingNumber;
    @Schema(description = "Carrier of the return: the one that delivered the order")
    private ShippingProvider carrier;
    private LocalDateTime requestedAt;
    @Schema(types = {"string", "null"})
    private LocalDateTime approvedAt;
    @Schema(types = {"string", "null"})
    private LocalDateTime rejectedAt;
    @Schema(types = {"string", "null"})
    private String rejectionReason;
    @Schema(types = {"string", "null"})
    private LocalDateTime receivedAt;
}
