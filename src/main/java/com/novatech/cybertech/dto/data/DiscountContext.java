package com.novatech.cybertech.dto.data;

import com.novatech.cybertech.entities.enums.DiscountCalculationType;
import lombok.Builder;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Builder
public record DiscountContext(
        String discountKey,
        DiscountCalculationType calculationType,
        BigDecimal percentage,
        BigDecimal fixedAmount,
        BigDecimal minOrderAmount,
        BigDecimal maxDiscountAmount,
        LocalDateTime startsAt,
        LocalDateTime endsAt,
        Integer maxUsesPerUser,
        // Loyalty rewards only (campaigns leave it null): the order ships for free.
        Boolean freeShipping
) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** True when these terms make the shipping free (null counts as false). */
    public boolean grantsFreeShipping() {
        return Boolean.TRUE.equals(freeShipping);
    }
}
