-- Loyalty points, session 2: an order can be paid with a loyalty reward.
-- discountFreeShipping: frozen with the other discount terms (DiscountTermsSnapshot), so a
-- modification of the order keeps the free shipping.
-- loyaltyTierKey / loyaltyPointsSpent: the reward used and its cost, given back on cancellation.
-- Every column is nullable: orders without reward leave them NULL.
ALTER TABLE orderTable
    ADD COLUMN discountFreeShipping BOOLEAN,
    ADD COLUMN loyaltyTierKey       VARCHAR(255),
    ADD COLUMN loyaltyPointsSpent   INT;
