package com.novatech.cybertech.dto.data;


import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderConfirmationPayload implements NotificationPayload {

    private UUID orderUuid;
    private BigDecimal totalAmount;
    private OrderStatus orderStatus;
    private UserContactDto userContactDto;
    private PaymentAttemptStatus paymentAttemptStatus;
    /** Amount excluding VAT frozen on the order; null on orders without VAT (docs/vat.md). */
    private BigDecimal totalExclTax;
    /** VAT frozen on the order; null on orders without VAT. */
    private BigDecimal totalVat;
    /** VAT per rate frozen on the order; null on orders without VAT. */
    private List<VatBreakdownLine> vatBreakdown;
}
