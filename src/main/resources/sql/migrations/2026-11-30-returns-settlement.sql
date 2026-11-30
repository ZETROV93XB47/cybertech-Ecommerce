-- 2026-11-30 — Product returns, session 2: inspection, settlement (refund amount, restock,
-- loyalty points), Stripe refund and its retries, return notifications.
-- Prod runs ddl-auto=validate: apply before deploying. Dev (ddl-auto=update) would add the columns
-- on startup but never widens the notificationType ENUM: apply it there too.
-- Idempotent: every column / index / constraint is added only when missing; the ENUM is redefined
-- with every value (running it twice changes nothing). New columns are nullable or have a DEFAULT.

-- Helper pattern: build the DDL only when information_schema says it is missing.

-- 1) returnRequestTable: inspection, settlement and refund tracking.
SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE returnRequestTable ADD COLUMN inspectedAt DATETIME(6) NULL', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnRequestTable' AND COLUMN_NAME = 'inspectedAt');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE returnRequestTable ADD COLUMN acceptedAt DATETIME(6) NULL', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnRequestTable' AND COLUMN_NAME = 'acceptedAt');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE returnRequestTable ADD COLUMN refusalReason VARCHAR(500) NULL', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnRequestTable' AND COLUMN_NAME = 'refusalReason');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- TRUE when this return completed the return of every unit of the order (shipping refunded too).
SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE returnRequestTable ADD COLUMN totalReturn BOOLEAN NOT NULL DEFAULT FALSE', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnRequestTable' AND COLUMN_NAME = 'totalReturn');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE returnRequestTable ADD COLUMN refundAmount DECIMAL(19, 2) NULL', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnRequestTable' AND COLUMN_NAME = 'refundAmount');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE returnRequestTable ADD COLUMN refundShippingAmount DECIMAL(19, 2) NULL', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnRequestTable' AND COLUMN_NAME = 'refundShippingAmount');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- JSON array of {rate, taxableAmount, vatAmount, amountInclTax} of the refund (future credit note).
SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE returnRequestTable ADD COLUMN vatBreakdown JSON NULL', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnRequestTable' AND COLUMN_NAME = 'vatBreakdown');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE returnRequestTable ADD COLUMN refundRequestedAt DATETIME(6) NULL', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnRequestTable' AND COLUMN_NAME = 'refundRequestedAt');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE returnRequestTable ADD COLUMN refundAttempts INT NOT NULL DEFAULT 0', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnRequestTable' AND COLUMN_NAME = 'refundAttempts');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE returnRequestTable ADD COLUMN refundLastError VARCHAR(1000) NULL', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnRequestTable' AND COLUMN_NAME = 'refundLastError');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE returnRequestTable ADD COLUMN refundedAt DATETIME(6) NULL', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnRequestTable' AND COLUMN_NAME = 'refundedAt');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- Auto-inspection (RECEIVED since ...) and refund retry (ACCEPTED since ...) lookups.
SET @ddl = (SELECT IF(COUNT(*) = 0, 'CREATE INDEX idx_return_request_status_received ON returnRequestTable (status, receivedAt)', 'DO 0')
            FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnRequestTable' AND INDEX_NAME = 'idx_return_request_status_received');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0, 'CREATE INDEX idx_return_request_status_accepted ON returnRequestTable (status, acceptedAt)', 'DO 0')
            FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnRequestTable' AND INDEX_NAME = 'idx_return_request_status_accepted');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2) returnItemTable: put back in stock after inspection (NULL until inspected).
SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE returnItemTable ADD COLUMN restocked BOOLEAN NULL', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'returnItemTable' AND COLUMN_NAME = 'restocked');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3) orderTable: sum of the refunded returns of the order.
SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE orderTable ADD COLUMN returnedAmount DECIMAL(19, 2) NULL', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orderTable' AND COLUMN_NAME = 'returnedAmount');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4) loyaltyTransactionTable: new type RETURN (type is a VARCHAR(20), no ENUM change needed).
-- A RETURN movement is linked to its return, not to the order: uk_loyalty_tx_order_type allows
-- one row per (order, type) and an order can have several returns. One RETURN row per return.
SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE loyaltyTransactionTable ADD COLUMN description VARCHAR(255) NULL', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'loyaltyTransactionTable' AND COLUMN_NAME = 'description');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE loyaltyTransactionTable ADD COLUMN returnRequestId BIGINT NULL', 'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'loyaltyTransactionTable' AND COLUMN_NAME = 'returnRequestId');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE loyaltyTransactionTable ADD CONSTRAINT uk_loyalty_tx_return_request UNIQUE (returnRequestId)', 'DO 0')
            FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'loyaltyTransactionTable' AND INDEX_NAME = 'uk_loyalty_tx_return_request');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ON DELETE SET NULL: the movement stays in the history when its return goes with its order.
SET @ddl = (SELECT IF(COUNT(*) = 0, 'ALTER TABLE loyaltyTransactionTable ADD CONSTRAINT fk_loyalty_tx_return_request FOREIGN KEY (returnRequestId) REFERENCES returnRequestTable (id) ON DELETE SET NULL', 'DO 0')
            FROM information_schema.TABLE_CONSTRAINTS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'loyaltyTransactionTable' AND CONSTRAINT_NAME = 'fk_loyalty_tx_return_request');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 5) notificationTable.notificationType is a MySQL ENUM (see 2026-11-19): list EVERY NotificationType
-- value, the four return notifications included, or their audit rows cannot be written.
ALTER TABLE notificationTable
    MODIFY COLUMN notificationType ENUM ('ORDER_CONFIRMATION', 'ORDER_UPDATE', 'SHIPPING_CONFIRMATION',
        'PAYMENT_CONFIRMATION', 'RECOMMENDATION_DIGEST', 'STOCK_ALERT', 'DELIVERY_CONFIRMATION',
        'RETURN_APPROVED', 'RETURN_RECEIVED', 'RETURN_REFUSED', 'RETURN_REFUNDED') NOT NULL;
