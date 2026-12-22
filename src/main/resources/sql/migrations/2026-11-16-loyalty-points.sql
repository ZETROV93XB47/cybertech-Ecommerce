-- 2026-11-16 — Loyalty points (session 1): delivery date on orders, accounts, movements, tiers.
-- Prod runs ddl-auto=validate: apply before deploying. Dev (ddl-auto=update) creates them on startup.
-- The five starter tiers are inserted by LoyaltyTierInitializer at startup when missing.

ALTER TABLE orderTable
    ADD COLUMN deliveredAt DATETIME(6) NULL;

CREATE TABLE IF NOT EXISTS loyaltyAccountTable
(
    id        BIGINT      NOT NULL AUTO_INCREMENT,
    uuid      BINARY(16)  NOT NULL UNIQUE,
    version   BIGINT      NOT NULL,
    createdAt DATETIME(6) NOT NULL,
    updatedAt DATETIME(6),

    userId    BIGINT      NOT NULL,
    balance   INT         NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_loyalty_account_user UNIQUE (userId),
    CONSTRAINT fk_loyalty_account_user FOREIGN KEY (userId) REFERENCES userTable (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS loyaltyTransactionTable
(
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    uuid            BINARY(16)  NOT NULL UNIQUE,
    version         BIGINT      NOT NULL,
    createdAt       DATETIME(6) NOT NULL,
    updatedAt       DATETIME(6),

    accountId       BIGINT      NOT NULL,
    type            VARCHAR(20) NOT NULL,
    points          INT         NOT NULL,
    remainingPoints INT,
    expiresAt       DATETIME(6),
    occurredAt      DATETIME(6) NOT NULL,
    orderId         BIGINT,
    tierKey         VARCHAR(50),
    PRIMARY KEY (id),
    CONSTRAINT uk_loyalty_tx_order_type UNIQUE (orderId, type),
    INDEX idx_loyalty_tx_account_occurred (accountId, occurredAt),
    INDEX idx_loyalty_tx_lot_expiry (type, remainingPoints, expiresAt),
    CONSTRAINT fk_loyalty_tx_account FOREIGN KEY (accountId) REFERENCES loyaltyAccountTable (id),
    CONSTRAINT fk_loyalty_tx_order FOREIGN KEY (orderId) REFERENCES orderTable (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS loyaltyTierTable
(
    id                BIGINT        NOT NULL AUTO_INCREMENT,
    uuid              BINARY(16)    NOT NULL UNIQUE,
    version           BIGINT        NOT NULL,
    createdAt         DATETIME(6)   NOT NULL,
    updatedAt         DATETIME(6),

    tierKey           VARCHAR(50)   NOT NULL,
    label             VARCHAR(100)  NOT NULL,
    requiredPoints    INT           NOT NULL,
    percentage        DECIMAL(5, 2),
    fixedAmount       DECIMAL(10, 2),
    minOrderAmount    DECIMAL(10, 2),
    maxDiscountAmount DECIMAL(10, 2),
    freeShipping      BOOLEAN       NOT NULL,
    active            BOOLEAN       NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_loyalty_tier_key UNIQUE (tierKey)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;
