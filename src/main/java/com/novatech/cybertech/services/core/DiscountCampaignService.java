package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.data.DiscountContext;
import com.novatech.cybertech.dto.response.order.PriceCalculationResultDto;
import com.novatech.cybertech.entities.UserEntity;

import java.util.List;

public interface DiscountCampaignService {

    DiscountContext getActiveDiscountContext(String discountKey);

    /**
     * Public-facing list of campaigns the customer can pick at checkout. Returns only
     * campaigns that are {@code enabled=true} AND inside their {@code [startsAt, endsAt]}
     * window at the moment of the call. Used to populate the discount selector in the UI.
     */
    List<DiscountContext> getAllActiveCampaigns();

    /**
     * Rejects a new order (or quote) that would use a campaign more often than its
     * {@code maxUsesPerUser} allows. Only a priced result where the discount was actually granted
     * ({@code discountAmount > 0}) is checked; one use = one order of {@code user} with that campaign
     * and a granted discount that is not canceled or refunded.
     *
     * @param user  the customer placing the order
     * @param price the price computed for the new order
     * @throws com.novatech.cybertech.exceptions.DiscountUsageLimitReachedException when the limit is reached
     */
    void checkUsageLimit(UserEntity user, PriceCalculationResultDto price);
}
