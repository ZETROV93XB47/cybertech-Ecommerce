package com.novatech.cybertech.dto.data;

import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.entities.enums.ShippingType;
import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Data
@Builder
public class OrderEventDto implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    private UUID orderUuid;
    private BigDecimal totalAmount;
    private OrderStatus orderStatus;
    private ShippingType shippingType;
    private UserContactDto userContactDto;
    private ShippingProvider shippingProvider;
    private PaymentAttemptStatus paymentAttemptStatus;
    /** Amount excluding VAT frozen on the order; null on orders without VAT (docs/vat.md). */
    private BigDecimal totalExclTax;
    /** VAT frozen on the order; null on orders without VAT. */
    private BigDecimal totalVat;
    /** VAT per rate frozen on the order; null on orders without VAT. */
    private List<VatBreakdownLine> vatBreakdown;
}