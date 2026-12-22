package com.novatech.cybertech.dto.response.creditnote;

import com.novatech.cybertech.dto.response.order.VatBreakdownDto;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** An issued credit note (accepted return), as listed to its customer (the PDF holds the full document). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreditNoteResponseDto {

    private UUID uuid;

    @Schema(description = "Credit note number", example = "AV-2026-000001")
    private String number;

    private LocalDateTime issuedAt;

    @Schema(description = "Number of the invoice it corrects", example = "FA-2026-000042")
    private String invoiceNumber;

    private UUID returnUuid;

    private UUID orderUuid;

    private BigDecimal totalExclTax;

    private BigDecimal totalVat;

    @Schema(description = "Refunded amount, VAT included")
    private BigDecimal totalInclTax;

    @Schema(example = "EUR")
    private String currency;

    private List<VatBreakdownDto> vatBreakdown;

    @Schema(description = "false while the PDF is being rendered: GET /credit-notes/{uuid}/pdf answers 409 INVOICE_PDF_NOT_READY")
    private boolean pdfAvailable;
}
