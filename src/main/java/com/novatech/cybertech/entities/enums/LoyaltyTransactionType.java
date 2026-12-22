package com.novatech.cybertech.entities.enums;

/** Kind of movement on a loyalty account ({@code LoyaltyTransactionEntity}). */
public enum LoyaltyTransactionType {
    /** Points earned by a delivered order: a lot, consumed oldest first, that expires. */
    EARN,
    /** Points spent on a tier reward. */
    REDEEM,
    /** Points given back because the order that used a reward was canceled. */
    REDEEM_CANCELED,
    /** Points of a lot that reached its expiry date unused. */
    EXPIRE,
    /**
     * Points earned on products the customer sent back (accepted return), taken back from the
     * lots that expire first; never below 0, the shortfall is written in the description.
     */
    RETURN
}
