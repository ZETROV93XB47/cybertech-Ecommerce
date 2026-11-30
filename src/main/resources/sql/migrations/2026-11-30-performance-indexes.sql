-- 2026-11-30 — Performance: indexes for the hot queries, duplicate indexes removed.
-- Measured with performance_schema.events_statements_summary_by_digest on the dev database
-- (see docs/performance.md). Prod runs ddl-auto=validate (it does not check indexes): apply
-- before or after deploying, the code does not depend on it. Dev (ddl-auto=update) creates the
-- new indexes declared on the entities but never drops one: apply it there too.
-- Idempotent: each index is added only when missing and dropped only when present.

-- ===== New indexes =====
-- CleanUpExpiredStockReservationsTasklet, every minute: WHERE reservationStatus = ? AND createdAt < ?
-- (full table scan on every run before).
SET @ddl = (SELECT IF(COUNT(*) = 0,
                      'ALTER TABLE stockTable ADD INDEX idx_stock_status_created (reservationStatus, createdAt)',
                      'DO 0')
            FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'stockTable' AND INDEX_NAME = 'idx_stock_status_created');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- Stripe webhook / outbox lookup by PaymentIntent id: WHERE stripePaymentID = ? (full scan before).
SET @ddl = (SELECT IF(COUNT(*) = 0,
                      'ALTER TABLE paymentTable ADD INDEX idx_payment_stripe_payment_id (stripePaymentID)',
                      'DO 0')
            FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'paymentTable' AND INDEX_NAME = 'idx_payment_stripe_payment_id');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- A customer's orders, newest first (order history, loyalty): WHERE userId = ? ORDER BY orderDate DESC
-- — no filesort. Also covers the userId foreign key.
SET @ddl = (SELECT IF(COUNT(*) = 0,
                      'ALTER TABLE orderTable ADD INDEX idx_order_user_date (userId, orderDate)',
                      'DO 0')
            FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orderTable' AND INDEX_NAME = 'idx_order_user_date');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- RedeliverFailedNotificationsTasklet: WHERE status = ? AND (lastAttemptAt IS NULL OR lastAttemptAt < ?)
-- ORDER BY lastAttemptAt LIMIT ? — filter and sort from the index. Replaces idx_notification_status.
SET @ddl = (SELECT IF(COUNT(*) = 0,
                      'ALTER TABLE notificationTable ADD INDEX idx_notification_status_last_attempt (status, lastAttemptAt)',
                      'DO 0')
            FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notificationTable' AND INDEX_NAME = 'idx_notification_status_last_attempt');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ===== Duplicate indexes (each write maintained them for nothing) =====
-- Left-prefix of idx_notification_status_last_attempt.
SET @ddl = (SELECT IF(COUNT(*) > 0,
                      'ALTER TABLE notificationTable DROP INDEX idx_notification_status',
                      'DO 0')
            FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notificationTable' AND INDEX_NAME = 'idx_notification_status');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- Same columns as UQ_ORDER_PRODUCT (order_uuid, product_uuid): the unnamed @UniqueConstraint
-- Hibernate created next to the one from databaseSchemaInitFile.sql. The entity now names it UQ_ORDER_PRODUCT.
SET @ddl = (SELECT IF(COUNT(*) > 0,
                      'ALTER TABLE stockTable DROP INDEX UKgxududc4gkbj7awvfl4dx847c',
                      'DO 0')
            FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'stockTable' AND INDEX_NAME = 'UKgxududc4gkbj7awvfl4dx847c');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- Left-prefix of UQ_ORDER_PRODUCT (order_uuid, product_uuid), which already serves WHERE order_uuid = ?.
SET @ddl = (SELECT IF(COUNT(*) > 0,
                      'ALTER TABLE stockTable DROP INDEX idx_stock_order_uuid',
                      'DO 0')
            FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'stockTable' AND INDEX_NAME = 'idx_stock_order_uuid');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- Same column as the UNIQUE index on discountType (unique = true on the entity column).
SET @ddl = (SELECT IF(COUNT(*) > 0,
                      'ALTER TABLE discount_campaign DROP INDEX idx_discount_campaign_type',
                      'DO 0')
            FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'discount_campaign' AND INDEX_NAME = 'idx_discount_campaign_type');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
