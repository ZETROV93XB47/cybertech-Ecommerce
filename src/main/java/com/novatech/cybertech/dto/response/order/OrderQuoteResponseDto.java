package com.novatech.cybertech.dto.response.order;

import com.novatech.cybertech.entities.enums.DiscountCalculationType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

/**
 * Price an order placed now from the caller's cart would have, with the same breakdown as
 * {@link OrderResponseDto}: {@code totalAmount = max(0, subtotalAmount - discountAmount) +
 * shippingCost}, all in {@link #currency}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderQuoteResponseDto {

    @Schema(description = "Sum of the cart lines at the products' current prices, before discount and shipping.")
    private BigDecimal subtotalAmount;

    @Schema(description = "Campaign the quote was computed with, NO_DISCOUNT if none.", example = "BLACK_FRIDAY")
    private String discountKey;

    @Schema(description = "Calculation type of the campaign (NONE for NO_DISCOUNT).")
    private DiscountCalculationType discountCalculationType;

    @Schema(description = "Discount granted on subtotalAmount; 0 when discountApplied is false.")
    private BigDecimal discountAmount;

    @Schema(description = "False when there is no campaign or when subtotalAmount is below minOrderAmount.")
    private boolean discountApplied;

    @Schema(description = "Minimum subtotal the campaign requires; null when it has none.", types = {"number", "null"})
    private BigDecimal minOrderAmount;

    private BigDecimal shippingCost;

    @Schema(description = "max(0, subtotalAmount - discountAmount) + shippingCost — what placing the order now would charge.")
    private BigDecimal totalAmount;

    @Schema(description = "totalAmount excluding VAT (prices are VAT-inclusive).", example = "80.00")
    private BigDecimal totalExclTax;

    @Schema(description = "VAT included in totalAmount: totalAmount = totalExclTax + totalVat.", example = "16.00")
    private BigDecimal totalVat;

    @Schema(description = "VAT per rate, highest rate first; amountInclTax sums to totalAmount. Empty when nothing is paid.")
    private List<VatBreakdownDto> vatBreakdown;

    @Schema(description = "ISO 4217 code of every amount.", example = "EUR")
    private String currency;

    @Schema(description = "Loyalty tier of the reward quoted (discountKey is then LOYALTY_<tierKey>); null without reward.", example = "GOLD", nullable = true)
    private String loyaltyTierKey;

    @Schema(description = "Points the reward would cost; null without reward.", example = "2500", nullable = true)
    private Integer loyaltyPointsCost;

    @Schema(description = "Store credit the caller can spend now, shown whether or not useStoreCredit is set.", example = "500.00")
    private BigDecimal storeCreditBalance;

    @Schema(description = "Store credit applied when useStoreCredit is set: min(storeCreditBalance, totalAmount); 0 otherwise.", example = "500.00")
    private BigDecimal storeCreditApplied;

    @Schema(description = "What the card would be charged: totalAmount - storeCreditApplied. 0 means no card payment.", example = "30.00")
    private BigDecimal amountToPay;
}
