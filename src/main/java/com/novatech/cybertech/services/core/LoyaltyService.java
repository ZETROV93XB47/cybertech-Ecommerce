package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.response.loyalty.LoyaltySummaryResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTierResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTransactionResponseDto;
import com.novatech.cybertech.entities.OrderEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Loyalty points: earned when an order is delivered (1 point per euro paid for the products),
 * shown as pending before that, spent on tier rewards, expired after
 * {@code cybertech.loyalty.points-validity}.
 */
public interface LoyaltyService {

    /**
     * Credits the points of a delivered order as a new lot, in the caller's transaction (the one
     * that marks the order delivered). At most once per order: a second call does nothing.
     *
     * @param order the order, already {@code DELIVERED}
     * @return the points credited, 0 when nothing was credited
     */
    int creditDeliveredOrder(OrderEntity order);

    /**
     * Expires the unspent points of one lot past its expiry date, in its own transaction.
     *
     * @param lotId id of an EARN transaction
     * @param now   the reference time of the run
     * @return the points expired, 0 when the lot was already empty or not expired
     */
    int expireLot(Long lotId, LocalDateTime now);

    /** Available and pending points of the user, next expiry and the rewards they unlock. */
    LoyaltySummaryResponseDto getMySummary(String keycloakId);

    /** The user's points history, one page. */
    Page<LoyaltyTransactionResponseDto> getMyHistory(String keycloakId, Pageable pageable);

    /** Active rewards, by required points. */
    List<LoyaltyTierResponseDto> getTiers();
}
