-- 2026-11-28 — Product returns, session 1: return requests and their lines.
-- Prod runs ddl-auto=validate: apply before deploying. Dev (ddl-auto=update) would create the
-- tables on startup: apply it first so the columns are exactly these. Idempotent (new tables only,
-- nothing changes on the existing ones).
--
-- returnRequestTable.status: REQUESTED, APPROVED, REJECTED, RECEIVED, ACCEPTED,
--                            REFUSED_AFTER_INSPECTION, REFUNDED (ReturnStatus).
-- returnRequestTable.reason: WITHDRAWAL, DEFECTIVE, WRONG_ITEM, DAMAGED_IN_TRANSIT (ReturnReason).
-- returnRequestTable.carrier: the order's shipping provider (DHL, FEDEX).
-- ON DELETE CASCADE: deleting an order (admin, delivered orders are deletable) or one of its lines
-- removes its returns with it.

CREATE TABLE IF NOT EXISTS returnRequestTable
(
    id                   BIGINT        NOT NULL AUTO_INCREMENT,
    uuid                 BINARY(16)    NOT NULL UNIQUE,
    version              BIGINT        NOT NULL,
    createdAt            DATETIME(6)   NOT NULL,
    updatedAt            DATETIME(6),

    orderId              BIGINT        NOT NULL,
    userId               BIGINT        NOT NULL,
    status               VARCHAR(30)   NOT NULL,
    reason               VARCHAR(30)   NOT NULL,
    comment              VARCHAR(1000),
    returnTrackingNumber VARCHAR(40),
    carrier              VARCHAR(20)   NOT NULL,
    requestedAt          DATETIME(6)   NOT NULL,
    approvedAt           DATETIME(6),
    rejectedAt           DATETIME(6),
    rejectionReason      VARCHAR(500),
    receivedAt           DATETIME(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_return_request_tracking_number UNIQUE (returnTrackingNumber),
    INDEX idx_return_request_status_approved (status, approvedAt),
    INDEX idx_return_request_user_requested (userId, requestedAt),
    CONSTRAINT fk_return_request_order FOREIGN KEY (orderId) REFERENCES orderTable (id) ON DELETE CASCADE,
    CONSTRAINT fk_return_request_user FOREIGN KEY (userId) REFERENCES userTable (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS returnItemTable
(
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    uuid            BINARY(16)  NOT NULL UNIQUE,
    version         BIGINT      NOT NULL,
    createdAt       DATETIME(6) NOT NULL,
    updatedAt       DATETIME(6),

    returnRequestId BIGINT      NOT NULL,
    orderItemId     BIGINT      NOT NULL,
    quantity        INT         NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_return_item_request FOREIGN KEY (returnRequestId) REFERENCES returnRequestTable (id) ON DELETE CASCADE,
    CONSTRAINT fk_return_item_order_item FOREIGN KEY (orderItemId) REFERENCES orderItemTable (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;
