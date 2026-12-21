package com.novatech.cybertech.dto.response.invoice;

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

/** An issued invoice, as listed to its customer and to the admins (the PDF holds the full document). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvoiceResponseDto {
    private UUID uuid;
    @Schema(description = "Gapless invoice number", example = "FA-2026-000001")
    private String number;
    private LocalDateTime issuedAt;
    private UUID orderUuid;
    private BigDecimal totalExclTax;
    private BigDecimal totalVat;
    private BigDecimal totalInclTax;
    @Schema(example = "EUR")
    private String currency;
    private List<VatBreakdownDto> vatBreakdown;
    @Schema(description = "Part of totalInclTax paid with store credit; null without", example = "500.00", nullable = true)
    private BigDecimal paidByStoreCredit;
    @Schema(description = "false while the PDF is being rendered: GET /invoices/{uuid}/pdf answers 409 INVOICE_PDF_NOT_READY")
    private boolean pdfAvailable;
}
