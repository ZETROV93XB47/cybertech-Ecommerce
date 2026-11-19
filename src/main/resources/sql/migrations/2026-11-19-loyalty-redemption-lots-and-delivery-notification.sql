-- 2026-11-19 — Points given back keep their expiry date; "order delivered" notification.
-- Prod runs ddl-auto=validate: apply before deploying.

-- Which lots a reward took its points from (and how many from each), so a canceled order gives
-- them back to the same lots, with their original expiry date.
CREATE TABLE IF NOT EXISTS loyaltyRedemptionLotTable
(
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    uuid         BINARY(16)  NOT NULL UNIQUE,
    version      BIGINT      NOT NULL,
    createdAt    DATETIME(6) NOT NULL,
    updatedAt    DATETIME(6),

    redemptionId BIGINT      NOT NULL,
    lotId        BIGINT      NOT NULL,
    points       INT         NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_loyalty_redemption_lot_redemption (redemptionId),
    CONSTRAINT fk_loyalty_redemption_lot_redemption FOREIGN KEY (redemptionId) REFERENCES loyaltyTransactionTable (id),
    CONSTRAINT fk_loyalty_redemption_lot_lot FOREIGN KEY (lotId) REFERENCES loyaltyTransactionTable (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;

-- notificationType was created by Hibernate as a MySQL ENUM with the types of that time; ddl-auto
-- never widens it, so RECOMMENDATION_DIGEST, STOCK_ALERT (and now DELIVERY_CONFIRMATION) audit
-- rows could not be written. List every NotificationType value.
ALTER TABLE notificationTable
    MODIFY COLUMN notificationType ENUM ('ORDER_CONFIRMATION', 'ORDER_UPDATE', 'SHIPPING_CONFIRMATION',
        'PAYMENT_CONFIRMATION', 'RECOMMENDATION_DIGEST', 'STOCK_ALERT', 'DELIVERY_CONFIRMATION') NOT NULL;
