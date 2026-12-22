-- 2026-11-28 — VAT (TVA), session 1: rate per product category, VAT frozen on orders.
-- Prod runs ddl-auto=validate: apply before deploying. Dev (ddl-auto=update) would add the
-- columns on startup, but would not backfill the existing orders: apply it there too.
-- Idempotent: columns are added only when missing, the backfill only touches rows still NULL.
--
-- Prices stay VAT-inclusive: nothing paid changes. Every current category is at 20 %, so the
-- existing orders are backfilled with a single 20 % group computed from totalAmount (shipping
-- included), exactly like VatCalculationUtils does: taxable = ROUND(total * 100 / 120, 2), VAT =
-- total - taxable (MySQL ROUND on DECIMAL rounds half away from zero = HALF_UP for these amounts).

-- 1) Rate per category. The DEFAULT matters: added NOT NULL to a table with rows, the column is
-- filled with it (without it MySQL would put 0, i.e. no VAT).
SET @ddl = (SELECT IF(COUNT(*) = 0,
                      'ALTER TABLE productCategorySchemaTable ADD COLUMN vatRate DECIMAL(5, 2) NOT NULL DEFAULT 20.00',
                      'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'productCategorySchemaTable' AND COLUMN_NAME = 'vatRate');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2) Rate frozen on each order line (nullable: legacy rows, backfilled below).
SET @ddl = (SELECT IF(COUNT(*) = 0,
                      'ALTER TABLE orderItemTable ADD COLUMN vatRate DECIMAL(5, 2) NULL',
                      'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orderItemTable' AND COLUMN_NAME = 'vatRate');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3) VAT of the order total (nullable: legacy rows, backfilled below).
SET @ddl = (SELECT IF(COUNT(*) = 0,
                      'ALTER TABLE orderTable ADD COLUMN totalExclTax DECIMAL(19, 2) NULL',
                      'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orderTable' AND COLUMN_NAME = 'totalExclTax');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
                      'ALTER TABLE orderTable ADD COLUMN totalVat DECIMAL(19, 2) NULL',
                      'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orderTable' AND COLUMN_NAME = 'totalVat');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- JSON array of {rate, taxableAmount, vatAmount, amountInclTax}, highest rate first (VatBreakdownLine).
SET @ddl = (SELECT IF(COUNT(*) = 0,
                      'ALTER TABLE orderTable ADD COLUMN vatBreakdown JSON NULL',
                      'DO 0')
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orderTable' AND COLUMN_NAME = 'vatBreakdown');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4) Backfill at 20 %.
START TRANSACTION;

UPDATE orderItemTable
SET vatRate = 20.00
WHERE vatRate IS NULL;

UPDATE orderTable
SET totalExclTax = ROUND(totalAmount * 100 / 120, 2),
    totalVat     = totalAmount - ROUND(totalAmount * 100 / 120, 2),
    -- Nothing paid: no VAT line, as VatCalculationUtils leaves out zero amounts.
    vatBreakdown = IF(totalAmount = 0, JSON_ARRAY(),
                      JSON_ARRAY(JSON_OBJECT('rate', 20.00,
                                             'taxableAmount', ROUND(totalAmount * 100 / 120, 2),
                                             'vatAmount', totalAmount - ROUND(totalAmount * 100 / 120, 2),
                                             'amountInclTax', totalAmount)))
WHERE totalExclTax IS NULL;

COMMIT;

-- Check: must return no row.
-- SELECT id, totalAmount, totalExclTax, totalVat, vatBreakdown FROM orderTable
-- WHERE totalExclTax IS NULL OR totalExclTax + totalVat <> totalAmount;
