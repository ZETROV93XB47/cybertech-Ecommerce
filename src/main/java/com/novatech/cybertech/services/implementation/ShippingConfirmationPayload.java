package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.data.NotificationPayload;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.entities.enums.ShippingType;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * <p><b>Phase 3 enabler:</b> {@code @NoArgsConstructor} + {@code @AllArgsConstructor}
 * are required so Jackson 3 can deserialize this payload through the
 * polymorphic {@link NotificationPayload} discriminator when the batch redrive
 * tasklet rebuilds a {@link com.novatech.cybertech.dto.data.NotificationContext}
 * from a persisted {@link com.novatech.cybertech.dto.data.NotificationRedrivePayload}
 * snapshot. {@code @Data} + {@code @Builder} alone generates an all-args
 * constructor that suppresses the default no-args one Jackson needs.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShippingConfirmationPayload implements NotificationPayload {
    private UUID orderUuid;
    private String userName;
    private ShippingType shippingType;
    private ShippingProvider shippingProvider;
    /** Total paid, VAT included; null in payloads written before invoices existed. */
    private BigDecimal totalAmount;
    /** Amount excluding VAT frozen on the order; null on orders without VAT. */
    private BigDecimal totalExclTax;
    /** VAT frozen on the order; null on orders without VAT. */
    private BigDecimal totalVat;
    /** VAT per rate frozen on the order; null on orders without VAT. */
    private List<VatBreakdownLine> vatBreakdown;
    /** Number of the invoice issued with the shipping (docs/invoices.md); null if none. */
    private String invoiceNumber;
}
