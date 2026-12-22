package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.data.LoyaltyReward;
import com.novatech.cybertech.dto.response.order.PriceCalculationResultDto;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.dto.response.loyalty.LoyaltySummaryResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTierResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTransactionResponseDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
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

    /**
     * The reward of tier {@code loyaltyTierKey} for {@code user}, to price an order or a quote.
     *
     * @return {@code null} when {@code loyaltyTierKey} is null or blank (no reward asked).
     * @throws com.novatech.cybertech.exceptions.LoyaltyRewardNotCombinableException when
     *         {@code discountKey} is a campaign (anything but NO_DISCOUNT).
     * @throws com.novatech.cybertech.exceptions.LoyaltyTierNotFoundException when no active tier has this key.
     * @throws com.novatech.cybertech.exceptions.InsufficientLoyaltyPointsException when the available points are below the tier's cost.
     */
    LoyaltyReward resolveReward(UserEntity user, String loyaltyTierKey, String discountKey);

    /**
     * Rejects a reward whose minimum products subtotal the priced cart does not reach (a reward
     * is never spent for nothing). Does nothing when {@code reward} is null.
     *
     * @throws com.novatech.cybertech.exceptions.LoyaltyRewardMinimumNotReachedException below the minimum.
     */
    void checkRewardApplicable(LoyaltyReward reward, PriceCalculationResultDto price);

    /**
     * Spends the points of the reward of a just-saved order ({@code loyaltyTierKey} and
     * {@code loyaltyPointsSpent}), the lots that expire first first, and records a REDEEM
     * movement — in the caller's transaction, so it rolls back with the order.
     *
     * @return the points spent, 0 for an order without reward.
     * @throws com.novatech.cybertech.exceptions.InsufficientLoyaltyPointsException when the balance no longer covers the cost.
     */
    int redeem(OrderEntity order);

    /**
     * Gives back the points an order spent on its reward (order canceled, refunded or deleted),
     * once, to the lots they were taken from: they keep their original expiry date, and points of
     * a lot that has expired in the meantime are not given back. Records a REDEEM_CANCELED movement.
     *
     * @return the points given back, 0 when the order spent none or already got them back.
     */
    int restoreRedeemedPoints(OrderEntity order);

    /**
     * Before an order is deleted: gives its reward points back, then unlinks its movements
     * (they stay in the history, without order).
     */
    void releaseOrder(OrderEntity order);

    /**
     * Takes back the points earned on the products of an accepted return (refund already set on
     * it), in the caller's transaction: {@link com.novatech.cybertech.utils.LoyaltyPointsUtils#pointsForReturn}
     * of its products refund, from the lots that expire first. Never below 0: what the balance
     * cannot cover is not taken and is written in the RETURN movement's description. Does nothing
     * when the order's points were never credited (no EARN movement) or the return already has
     * its RETURN movement.
     *
     * @param returnRequest          the accepted return ({@code refundAmount}, {@code refundShippingAmount}, {@code totalReturn} set)
     * @param productsRefundedBefore products part of the order's returns accepted before this one
     * @return the points actually removed
     */
    int removeReturnedPoints(ReturnRequestEntity returnRequest, BigDecimal productsRefundedBefore);
}
