-- 2026-11-30 — Transactional outbox for the Stripe payment outcomes (succeeded / failed / refunded).
-- Prod runs ddl-auto=validate: apply before deploying. Dev (ddl-auto=update) would create the
-- table on startup: apply it first so the columns are exactly these. Idempotent (new table only,
-- nothing changes on the existing ones).
--
-- paymentOutboxTable.eventType: SUCCEEDED, FAILED, REFUNDED (PaymentOutboxEventType).
-- paymentOutboxTable.status: PENDING, DONE, FAILED (OutboxStatus, shared with keycloak_outbox).
-- stripeEventId: the Stripe event id (evt_...), or backfill_<pi_...> for a row created by the
-- recovery job for an order left unpaid although its payment succeeded. Unique: one row per event.
-- stripeObjectId: data.object.id of the event (pi_... for payment_intent.*, ch_... for charge.refunded).
-- orderUuid: raw metadata.order_uuid of the event (no foreign key: the row is an audit trail and
-- must survive the deletion of its order).

CREATE TABLE IF NOT EXISTS paymentOutboxTable
(
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    uuid           BINARY(16)    NOT NULL UNIQUE,
    version        BIGINT        NOT NULL,
    createdAt      DATETIME(6)   NOT NULL,
    updatedAt      DATETIME(6),

    eventType      VARCHAR(16)   NOT NULL,
    status         VARCHAR(16)   NOT NULL,
    stripeEventId  VARCHAR(128)  NOT NULL,
    stripeObjectId VARCHAR(128),
    orderUuid      VARCHAR(64),
    attempts       INT           NOT NULL,
    lastError      VARCHAR(1000),
    nextAttemptAt  DATETIME(6)   NOT NULL,
    processedAt    DATETIME(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_outbox_stripe_event_id UNIQUE (stripeEventId),
    INDEX idx_payment_outbox_status_next_attempt (status, nextAttemptAt),
    INDEX idx_payment_outbox_stripe_object (stripeObjectId, eventType)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;
