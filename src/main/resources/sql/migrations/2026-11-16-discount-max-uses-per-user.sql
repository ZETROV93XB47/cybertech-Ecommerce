-- 2026-11-16 — Per-customer usage limit on discount campaigns.
-- discount_campaign.maxUsesPerUser: how many orders one customer may place with the campaign
-- applied; NULL = unlimited (every existing campaign keeps its current behaviour).
-- Prod runs ddl-auto=validate: apply before deploying. Dev (ddl-auto=update) adds it on startup.

ALTER TABLE discount_campaign
    ADD COLUMN maxUsesPerUser INT NULL;

-- Example: one use per customer for a welcome campaign.
-- UPDATE discount_campaign SET maxUsesPerUser = 1 WHERE discountType = 'WELCOME';
