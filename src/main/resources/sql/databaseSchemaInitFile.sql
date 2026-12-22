CREATE DATABASE IF NOT EXISTS cybertechDB;
CREATE DATABASE IF NOT EXISTS keycloakDB;
GRANT ALL PRIVILEGES ON keycloakDB.* TO 'rookie'@'%';

FLUSH PRIVILEGES;

CREATE DATABASE IF NOT EXISTS cybertechDB;


use cybertechDB;

CREATE DATABASE IF NOT EXISTS cybertechDB;

CREATE TABLE userTable
(
    -- Hérité de BaseEntity
    id                         BIGINT       NOT NULL AUTO_INCREMENT,
    uuid                       BINARY(16) NOT NULL UNIQUE,
    version                    BIGINT       NOT NULL,
    createdAt                  DATETIME     NOT NULL,
    updatedAt                  DATETIME,

    -- Champs spécifiques à UserEntity
    email                      VARCHAR(254) NOT NULL UNIQUE,
    firstName                  VARCHAR(50),
    lastName                   VARCHAR(50),
    sex                        VARCHAR(255) NOT NULL, -- EnumType.STRING
    address_street             VARCHAR(255),
    address_city               VARCHAR(255),
    address_zip_code           VARCHAR(20),
    address_country            VARCHAR(255),
    birthDate                  DATE,
    keycloakId                 VARCHAR(100) NOT NULL UNIQUE,
    role                       VARCHAR(255) NOT NULL, -- EnumType.STRING
    phoneNumber                VARCHAR(50),
    isActive                   BOOLEAN      NOT NULL,
    defaultCommunicationChanel VARCHAR(255) NOT NULL, -- EnumType.STRING (supposé)
    numberOfHatefulComments    INT          NOT NULL,
    recommendationEmailEnabled BOOLEAN      NOT NULL DEFAULT TRUE,
    recommendationEmailUnsubscribeToken BINARY(16) UNIQUE,

    PRIMARY KEY (id)
);


CREATE TABLE productTable
(
    -- Hérité de BaseEntity
    id            BIGINT         NOT NULL AUTO_INCREMENT,
    uuid          BINARY(16) NOT NULL UNIQUE,
    version       BIGINT         NOT NULL,
    createdAt     DATETIME       NOT NULL,
    updatedAt     DATETIME,

    -- Champs spécifiques à ProductEntity
    name          VARCHAR(255)   NOT NULL,
    price         DECIMAL(19, 2) NOT NULL,
    brand         VARCHAR(255)   NOT NULL, -- EnumType.STRING
    category      VARCHAR(255)   NOT NULL, -- EnumType.STRING
    photo         VARCHAR(255),
    stock         INTEGER        NOT NULL,
    reservedStock INTEGER        NOT NULL DEFAULT 0,
    description   TEXT,
    attributes    JSON           NOT NULL,

    PRIMARY KEY (id)
);


CREATE TABLE paymentAttemptTable
(
    -- Hérité de BaseEntity
    id             BIGINT         NOT NULL AUTO_INCREMENT,
    uuid           BINARY(16)     NOT NULL UNIQUE,
    version        BIGINT         NOT NULL,

    -- Champs spécifiques à PaymentAttemptEntity
    amount         DECIMAL(19, 2) NOT NULL,
    currency       VARCHAR(10)    NOT NULL,
    paymentType    VARCHAR(255)   NOT NULL, -- EnumType.STRING
    transactionType VARCHAR(255)  NOT NULL, -- EnumType.STRING (PAYMENT, REFUND)
    status         VARCHAR(255)   NOT NULL, -- EnumType.STRING
    stripePaymentID    VARCHAR(255),
    idempotencyKey VARCHAR(80)    NOT NULL,
    createdAt      DATETIME       NOT NULL,
    updatedAt      DATETIME,

    -- Relation ManyToOne vers OrderEntity
    orderId        BIGINT         NOT NULL,

    PRIMARY KEY (id),

    -- Contrainte d'unicité sur idempotencyKey
    CONSTRAINT uk_payment_attempt_idem UNIQUE (idempotencyKey)
);


CREATE TABLE stockTable
(
    -- Hérité de BaseEntity
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    uuid              BINARY(16) NOT NULL UNIQUE,
    version           BIGINT       NOT NULL,

    -- Champs spécifiques à StockEntity
    order_uuid        BINARY(16) NOT NULL,
    product_uuid      BINARY(16) NOT NULL,
    quantity          INT          NOT NULL,
    reservationStatus VARCHAR(255) NOT NULL, -- EnumType.STRING
    createdAt         DATETIME     NOT NULL,
    updatedAt         DATETIME,

    PRIMARY KEY (id),

    -- Contrainte d'unicité pour assurer une seule ligne par commande/produit
    UNIQUE KEY UQ_ORDER_PRODUCT (order_uuid, product_uuid)
);


CREATE TABLE bankCardTable
(
    -- Hérité de BaseEntity
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    uuid           BINARY(16) NOT NULL UNIQUE,
    version        BIGINT       NOT NULL,
    createdAt      DATETIME     NOT NULL,
    updatedAt      DATETIME,

    -- Champs spécifiques à BankCardEntity
    cardHolderName VARCHAR(100) NOT NULL,
    expiryDate     VARCHAR(7)   NOT NULL, -- MM/YYYY
    cardType       VARCHAR(255) NOT NULL, -- EnumType.STRING

    -- Relation ManyToOne vers UserEntity
    user_id        BIGINT       NOT NULL,

    PRIMARY KEY (id),

    -- Contrainte de clé étrangère
    FOREIGN KEY (user_id) REFERENCES userTable (id)
);


CREATE TABLE reviewTable
(
    -- Hérité de BaseEntity
    id        BIGINT   NOT NULL AUTO_INCREMENT,
    uuid      BINARY(16) NOT NULL UNIQUE,
    version   BIGINT   NOT NULL,

    -- Champs spécifiques à ReviewEntity
    rating    INTEGER  NOT NULL,
    comment   TEXT,
    isHateful BOOLEAN  NOT NULL,
    orderUuid BINARY(16),        -- Commande d'achat du produit (nullable pour les avis antérieurs)
    createdAt DATETIME NOT NULL,
    updatedAt DATETIME,

    -- Relations ManyToOne
    reviewId  BIGINT,            -- Clé étrangère vers ProductEntity (nommé étrangement 'reviewId' dans l'entité)
    userId    BIGINT   NOT NULL, -- Clé étrangère vers UserEntity

    PRIMARY KEY (id),

    -- Contraintes de clés étrangères
    -- Le nom de la colonne 'reviewId' dans l'entité semble pointer vers un produit
    FOREIGN KEY (reviewId) REFERENCES productTable (id),
    FOREIGN KEY (userId) REFERENCES userTable (id),

    -- Un seul avis par utilisateur et produit (ReviewManagementServiceImp#create)
    CONSTRAINT uk_review_user_product UNIQUE (userId, reviewId),

     -- Contrainte pour valider le rating au niveau de la base de données
     CONSTRAINT chk_rating CHECK (rating >= 1 AND rating <= 5)
);

CREATE TABLE cartTable
(
    -- Hérité de BaseEntity
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    uuid          BINARY(16)   NOT NULL UNIQUE,
    version       BIGINT       NOT NULL,

    -- Champs spécifiques à CartEntity
    userId        BIGINT       NOT NULL,
    createdAt     DATETIME     NOT NULL,
    updatedAt     DATETIME,

    PRIMARY KEY (id),
    -- One cart per user — closes the concurrent-add race in
    -- CartServiceImp.addItemsToCart. The Redis lock + SELECT ... FOR UPDATE serialise
    -- the read-modify-write *when a row already exists*, but two concurrent first-time
    -- inserts could both succeed without this constraint. Combined with the
    -- retry-once-on-DataIntegrityViolationException path in the service, the second
    -- insert deterministically falls back to "load the row the other thread just wrote
    -- and continue mutating".
    UNIQUE KEY uk_cart_user (userId),
    FOREIGN KEY (userId) REFERENCES userTable (id)
);

CREATE TABLE cartItemTable
(
    -- Hérité de BaseEntity
    id            BIGINT         NOT NULL AUTO_INCREMENT,
    uuid          BINARY(16)     NOT NULL UNIQUE,
    version       BIGINT         NOT NULL,
    createdAt     DATETIME       NOT NULL,
    updatedAt     DATETIME,

    -- Champs spécifiques à CartItemEntity
    quantity      INTEGER        NOT NULL,
    unitPrice     DECIMAL(10, 2) NOT NULL,
    cartId        BIGINT         NOT NULL,
    productEntity BIGINT         NOT NULL, -- FK to productTable
    addedAt       DATETIME       NOT NULL,

    PRIMARY KEY (id),
    FOREIGN KEY (cartId) REFERENCES cartTable (id),
    FOREIGN KEY (productEntity) REFERENCES productTable (id)
);

CREATE TABLE orderTable
(
    -- Hérité de BaseEntity
    id               BIGINT         NOT NULL AUTO_INCREMENT,
    uuid             BINARY(16) NOT NULL UNIQUE,
    version          BIGINT         NOT NULL,
    createdAt        DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,

    -- Champs spécifiques à OrderEntity
    orderDate        DATETIME       NOT NULL,
    totalAmount      DECIMAL(19, 2) NOT NULL,
    currency         VARCHAR(10)    NOT NULL,
    shippingStreet   VARCHAR(255)   NOT NULL,
    shippingCity     VARCHAR(255)   NOT NULL,
    shippingZipCode  VARCHAR(20)    NOT NULL,
    shippingCountry  VARCHAR(255)   NOT NULL,
    status           VARCHAR(255)   NOT NULL, -- EnumType.STRING
    shippingType     VARCHAR(255)   NOT NULL, -- EnumType.STRING
    shippingProvider VARCHAR(255)   NOT NULL, -- EnumType.STRING
    discountType     VARCHAR(255)   NOT NULL, -- EnumType.STRING
    -- Détail du prix (nullable : commandes antérieures)
    subtotalAmount          DECIMAL(19, 2),
    discountAmount          DECIMAL(19, 2),
    shippingCost            DECIMAL(19, 2),
    -- TVA du total (prix TTC), figée à la commande (nullable : commandes antérieures)
    totalExclTax            DECIMAL(19, 2),
    totalVat                DECIMAL(19, 2),
    vatBreakdown            JSON,            -- [{rate, taxableAmount, vatAmount, amountInclTax}]
    -- Instantané des conditions de la remise au moment de la commande (DiscountTermsSnapshot)
    discountCalculationType VARCHAR(255),   -- EnumType.STRING
    discountPercentage      DECIMAL(5, 2),
    discountFixedAmount     DECIMAL(19, 2),
    discountMinOrderAmount  DECIMAL(19, 2),
    discountMaxAmount       DECIMAL(19, 2),
    discountFreeShipping    BOOLEAN,         -- récompense fidélité : livraison offerte
    -- Récompense fidélité utilisée (nullable : commande sans récompense)
    loyaltyTierKey          VARCHAR(255),
    loyaltyPointsSpent      INT,
    -- Dates de livraison indicatives (nullable : commandes antérieures)
    estimatedDeliveryFrom   DATE,
    estimatedDeliveryTo     DATE,
    -- Date de livraison (statut DELIVERED, points de fidélité disponibles)
    deliveredAt             DATETIME(6),
    updatedAt        DATETIME,

    -- Relations ManyToOne et OneToOne
    userId           BIGINT,                  -- Vers UserEntity

    PRIMARY KEY (id),

    -- Contraintes de clés étrangères (PaymentEntity est également déduit)
    FOREIGN KEY (userId) REFERENCES userTable (id)
);

-- Ajout de la contrainte FK pour paymentAttemptTable vers orderTable
-- Note: Cela crée une dépendance circulaire potentielle si on insère les deux en même temps,
-- mais c'est cohérent avec le modèle objet.
ALTER TABLE paymentAttemptTable
ADD CONSTRAINT FK_PaymentAttempt_Order
FOREIGN KEY (orderId) REFERENCES orderTable (id);


CREATE TABLE orderItemTable
(
    -- Hérité de BaseEntity
    id            BIGINT         NOT NULL AUTO_INCREMENT,
    uuid          BINARY(16) NOT NULL UNIQUE,
    version       BIGINT         NOT NULL,
    createdAt     DATETIME       NOT NULL,
    updatedAt     DATETIME,

    -- Champs spécifiques à OrderItemEntity
    quantity      INTEGER        NOT NULL,
    unitPrice     DECIMAL(10, 2) NOT NULL,
    subtotal      DECIMAL(10, 2) NOT NULL,
    vatRate       DECIMAL(5, 2),           -- taux de TVA figé (nullable : lignes antérieures)

    -- Relations ManyToOne
    orderId       BIGINT         NOT NULL,
    productEntity BIGINT         NOT NULL, -- Supposé être la clé étrangère vers productTable

    PRIMARY KEY (id),

    -- Contraintes de clés étrangères
    FOREIGN KEY (orderId) REFERENCES orderTable (id),
    -- On suppose l'existence de la table productTable
    FOREIGN KEY (productEntity) REFERENCES productTable (id)
);


-- Autogenerated: do not edit this file

-- One row per product sent in a suggestion e-mail (RECOMMENDATION_DIGEST_JOB):
-- generatedAt = send date. Used to send at most one e-mail per day and not to repeat products.
CREATE TABLE recommendationTable
(
    id          BIGINT     NOT NULL AUTO_INCREMENT,
    uuid        BINARY(16) NOT NULL UNIQUE,
    version     BIGINT     NOT NULL,
    createdAt   DATETIME   NOT NULL,
    updatedAt   DATETIME,

    userId      BIGINT     NOT NULL,
    productId   BIGINT     NOT NULL,
    score       DOUBLE     NOT NULL,
    generatedAt DATETIME   NOT NULL,

    PRIMARY KEY (id),
    INDEX idx_recommendation_user_generated (userId, generatedAt),
    FOREIGN KEY (userId) REFERENCES userTable (id),
    FOREIGN KEY (productId) REFERENCES productTable (id)
);


-- Back-in-stock alerts (STOCK_ALERT_JOB): one row per (user, product), reused when the user
-- subscribes again. status: PENDING, NOTIFIED, CANCELLED, EXPIRED.
CREATE TABLE stockAlertTable
(
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    uuid        BINARY(16)  NOT NULL UNIQUE,
    version     BIGINT      NOT NULL,
    createdAt   DATETIME    NOT NULL,
    updatedAt   DATETIME,

    userId      BIGINT      NOT NULL,
    productId   BIGINT      NOT NULL,
    status      VARCHAR(20) NOT NULL,
    requestedAt DATETIME    NOT NULL,
    notifiedAt  DATETIME,

    PRIMARY KEY (id),
    CONSTRAINT uk_stock_alert_user_product UNIQUE (userId, productId),
    INDEX idx_stock_alert_status_product (status, productId),
    FOREIGN KEY (userId) REFERENCES userTable (id),
    FOREIGN KEY (productId) REFERENCES productTable (id)
);


CREATE TABLE BATCH_JOB_INSTANCE  (
	JOB_INSTANCE_ID BIGINT  NOT NULL PRIMARY KEY ,
	VERSION BIGINT ,
	JOB_NAME VARCHAR(100) NOT NULL,
	JOB_KEY VARCHAR(32) NOT NULL,
	constraint JOB_INST_UN unique (JOB_NAME, JOB_KEY)
) ENGINE=InnoDB;

CREATE TABLE BATCH_JOB_EXECUTION  (
	JOB_EXECUTION_ID BIGINT  NOT NULL PRIMARY KEY ,
	VERSION BIGINT  ,
	JOB_INSTANCE_ID BIGINT NOT NULL,
	CREATE_TIME DATETIME(6) NOT NULL,
	START_TIME DATETIME(6) DEFAULT NULL ,
	END_TIME DATETIME(6) DEFAULT NULL ,
	STATUS VARCHAR(10) ,
	EXIT_CODE VARCHAR(2500) ,
	EXIT_MESSAGE VARCHAR(2500) ,
	LAST_UPDATED DATETIME(6),
	constraint JOB_INST_EXEC_FK foreign key (JOB_INSTANCE_ID)
	references BATCH_JOB_INSTANCE(JOB_INSTANCE_ID)
) ENGINE=InnoDB;

CREATE TABLE BATCH_JOB_EXECUTION_PARAMS  (
	JOB_EXECUTION_ID BIGINT NOT NULL ,
	PARAMETER_NAME VARCHAR(100) NOT NULL ,
	PARAMETER_TYPE VARCHAR(100) NOT NULL ,
	PARAMETER_VALUE VARCHAR(2500) ,
	IDENTIFYING CHAR(1) NOT NULL ,
	constraint JOB_EXEC_PARAMS_FK foreign key (JOB_EXECUTION_ID)
	references BATCH_JOB_EXECUTION(JOB_EXECUTION_ID)
) ENGINE=InnoDB;

CREATE TABLE BATCH_STEP_EXECUTION  (
	STEP_EXECUTION_ID BIGINT  NOT NULL PRIMARY KEY ,
	VERSION BIGINT NOT NULL,
	STEP_NAME VARCHAR(100) NOT NULL,
	JOB_EXECUTION_ID BIGINT NOT NULL,
	CREATE_TIME DATETIME(6) NOT NULL,
	START_TIME DATETIME(6) DEFAULT NULL ,
	END_TIME DATETIME(6) DEFAULT NULL ,
	STATUS VARCHAR(10) ,
	COMMIT_COUNT BIGINT ,
	READ_COUNT BIGINT ,
	FILTER_COUNT BIGINT ,
	WRITE_COUNT BIGINT ,
	READ_SKIP_COUNT BIGINT ,
	WRITE_SKIP_COUNT BIGINT ,
	PROCESS_SKIP_COUNT BIGINT ,
	ROLLBACK_COUNT BIGINT ,
	EXIT_CODE VARCHAR(2500) ,
	EXIT_MESSAGE VARCHAR(2500) ,
	LAST_UPDATED DATETIME(6),
	constraint JOB_EXEC_STEP_FK foreign key (JOB_EXECUTION_ID)
	references BATCH_JOB_EXECUTION(JOB_EXECUTION_ID)
) ENGINE=InnoDB;

CREATE TABLE BATCH_STEP_EXECUTION_CONTEXT  (
	STEP_EXECUTION_ID BIGINT NOT NULL PRIMARY KEY,
	SHORT_CONTEXT VARCHAR(2500) NOT NULL,
	SERIALIZED_CONTEXT TEXT ,
	constraint STEP_EXEC_CTX_FK foreign key (STEP_EXECUTION_ID)
	references BATCH_STEP_EXECUTION(STEP_EXECUTION_ID)
) ENGINE=InnoDB;

CREATE TABLE BATCH_JOB_EXECUTION_CONTEXT  (
	JOB_EXECUTION_ID BIGINT NOT NULL PRIMARY KEY,
	SHORT_CONTEXT VARCHAR(2500) NOT NULL,
	SERIALIZED_CONTEXT TEXT ,
	constraint JOB_EXEC_CTX_FK foreign key (JOB_EXECUTION_ID)
	references BATCH_JOB_EXECUTION(JOB_EXECUTION_ID)
) ENGINE=InnoDB;

CREATE TABLE BATCH_STEP_EXECUTION_SEQ (
	ID BIGINT NOT NULL,
	UNIQUE_KEY CHAR(1) NOT NULL,
	constraint UNIQUE_KEY_UN unique (UNIQUE_KEY)
) ENGINE=InnoDB;

INSERT INTO BATCH_STEP_EXECUTION_SEQ (ID, UNIQUE_KEY) select * from (select 0 as ID, '0' as UNIQUE_KEY) as tmp where not exists(select * from BATCH_STEP_EXECUTION_SEQ);

CREATE TABLE BATCH_JOB_EXECUTION_SEQ (
	ID BIGINT NOT NULL,
	UNIQUE_KEY CHAR(1) NOT NULL,
	constraint UNIQUE_KEY_UN unique (UNIQUE_KEY)
) ENGINE=InnoDB;

INSERT INTO BATCH_JOB_EXECUTION_SEQ (ID, UNIQUE_KEY) select * from (select 0 as ID, '0' as UNIQUE_KEY) as tmp where not exists(select * from BATCH_JOB_EXECUTION_SEQ);

CREATE TABLE BATCH_JOB_SEQ (
	ID BIGINT NOT NULL,
	UNIQUE_KEY CHAR(1) NOT NULL,
	constraint UNIQUE_KEY_UN unique (UNIQUE_KEY)
) ENGINE=InnoDB;

INSERT INTO BATCH_JOB_SEQ (ID, UNIQUE_KEY) select * from (select 0 as ID, '0' as UNIQUE_KEY) as tmp where not exists(select * from BATCH_JOB_SEQ);

CREATE TABLE discount_campaign
(
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    uuid               BINARY(16)    NOT NULL UNIQUE,
    version            BIGINT        NOT NULL,
    createdAt          DATETIME(6)   NOT NULL,
    updatedAt          DATETIME(6),
    discountType       VARCHAR(50)   NOT NULL UNIQUE,
    calculationType    VARCHAR(50)   NOT NULL,
    enabled            BOOLEAN       NOT NULL DEFAULT FALSE,
    percentage         DECIMAL(5, 2),
    fixedAmount        DECIMAL(10, 2),
    minOrderAmount     DECIMAL(10, 2),
    maxDiscountAmount  DECIMAL(10, 2),
    startsAt           DATETIME(6),
    endsAt             DATETIME(6),
    priority           INT,
    maxUsesPerUser     INT,
    PRIMARY KEY (id),
    INDEX idx_discount_campaign_type (discountType),
    INDEX idx_discount_campaign_enabled (enabled)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;

CREATE TABLE keycloak_outbox
(
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    uuid          BINARY(16)    NOT NULL UNIQUE,
    version       BIGINT        NOT NULL,
    createdAt     DATETIME(6)   NOT NULL,
    updatedAt     DATETIME(6),
    operationType VARCHAR(16)   NOT NULL,
    status        VARCHAR(16)   NOT NULL,
    keycloakId    VARCHAR(255),
    email         VARCHAR(255),
    payload       VARCHAR(2000),
    attempts      INT           NOT NULL DEFAULT 0,
    lastError     VARCHAR(1000),
    PRIMARY KEY (id),
    INDEX idx_outbox_status (status),
    INDEX idx_outbox_email (email)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;

-- Points de fidélité (2026-11-16)
CREATE TABLE loyaltyAccountTable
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

CREATE TABLE loyaltyTransactionTable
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

CREATE TABLE loyaltyTierTable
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

-- Lots dont une récompense a pris ses points (rendus aux mêmes lots si la commande est annulée)
CREATE TABLE loyaltyRedemptionLotTable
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

-- Retours produit (session 1) : demandes de retour et leurs lignes (voir docs/returns.md)
CREATE TABLE returnRequestTable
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

CREATE TABLE returnItemTable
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

CREATE TABLE paymentOutboxTable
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

-- 2026-11-30 — Product returns, session 2: inspection, settlement, refund, notifications
-- (src/main/resources/sql/migrations/2026-11-30-returns-settlement.sql, idempotent version).
-- notificationTable is created by Hibernate (not in this file): the migration also redefines its
-- notificationType ENUM with RETURN_APPROVED, RETURN_RECEIVED, RETURN_REFUSED, RETURN_REFUNDED.
ALTER TABLE returnRequestTable
    ADD COLUMN inspectedAt          DATETIME(6)    NULL,
    ADD COLUMN acceptedAt           DATETIME(6)    NULL,
    ADD COLUMN refusalReason        VARCHAR(500)   NULL,
    ADD COLUMN totalReturn          BOOLEAN        NOT NULL DEFAULT FALSE,
    ADD COLUMN refundAmount         DECIMAL(19, 2) NULL,
    ADD COLUMN refundShippingAmount DECIMAL(19, 2) NULL,
    ADD COLUMN vatBreakdown         JSON           NULL,
    ADD COLUMN refundRequestedAt    DATETIME(6)    NULL,
    ADD COLUMN refundAttempts       INT            NOT NULL DEFAULT 0,
    ADD COLUMN refundLastError      VARCHAR(1000)  NULL,
    ADD COLUMN refundedAt           DATETIME(6)    NULL,
    ADD INDEX idx_return_request_status_received (status, receivedAt),
    ADD INDEX idx_return_request_status_accepted (status, acceptedAt);

ALTER TABLE returnItemTable
    ADD COLUMN restocked BOOLEAN NULL;

ALTER TABLE orderTable
    ADD COLUMN returnedAmount DECIMAL(19, 2) NULL;

-- loyaltyTransactionTable.type gains RETURN (VARCHAR column, no ENUM to change).
ALTER TABLE loyaltyTransactionTable
    ADD COLUMN description     VARCHAR(255) NULL,
    ADD COLUMN returnRequestId BIGINT       NULL,
    ADD CONSTRAINT uk_loyalty_tx_return_request UNIQUE (returnRequestId),
    ADD CONSTRAINT fk_loyalty_tx_return_request FOREIGN KEY (returnRequestId) REFERENCES returnRequestTable (id) ON DELETE SET NULL;

-- 2026-11-30 — Performance indexes (migrations/2026-11-30-performance-indexes.sql). paymentTable
-- and notificationTable are not created by this file: Hibernate (ddl-auto=update) creates their
-- indexes from the entities.
ALTER TABLE stockTable
    ADD INDEX idx_stock_status_created (reservationStatus, createdAt);

ALTER TABLE orderTable
    ADD INDEX idx_order_user_date (userId, orderDate);

ALTER TABLE discount_campaign
    DROP INDEX idx_discount_campaign_type;

-- 2026-12-17 — Invoices (docs/invoices.md, TVA 2/2 lot A). No real production: no migration script.
ALTER TABLE orderItemTable
    ADD COLUMN productName VARCHAR(255) NULL;   -- product name frozen at order time (invoice designation)

ALTER TABLE orderTable
    ADD COLUMN invoiceUuid   BINARY(16)  NULL,  -- invoice issued at shipping (denormalized, no inverse @OneToOne)
    ADD COLUMN invoiceNumber VARCHAR(32) NULL;

-- Invoice: frozen snapshot of the order at shipping time, never updated except for its PDF columns.
CREATE TABLE invoiceTable
(
    id             BIGINT         NOT NULL AUTO_INCREMENT,
    uuid           BINARY(16)     NOT NULL UNIQUE,
    version        BIGINT         NOT NULL,
    createdAt      DATETIME(6)    NOT NULL,
    updatedAt      DATETIME(6),

    number         VARCHAR(32)    NOT NULL,   -- FA-<year>-<id on 6 digits>, set right after the insert
    issuedAt       DATETIME(6)    NOT NULL,
    orderId        BIGINT         NOT NULL,
    orderUuid      BINARY(16)     NOT NULL,
    orderDate      DATETIME(6)    NOT NULL,
    seller         JSON           NOT NULL,
    buyer          JSON           NOT NULL,
    invoiceLines   JSON           NOT NULL,   -- "lines" is a MySQL reserved word
    discountLabel  VARCHAR(255),
    discountAmount DECIMAL(19, 2) NOT NULL,
    totalExclTax   DECIMAL(19, 2) NOT NULL,
    totalVat       DECIMAL(19, 2) NOT NULL,
    totalInclTax   DECIMAL(19, 2) NOT NULL,
    currency       VARCHAR(3)     NOT NULL,
    vatBreakdown   JSON           NOT NULL,
    paidAt         DATETIME(6),
    lateIssue      BOOLEAN        NOT NULL,
    pdfKey         VARCHAR(255),
    pdfSha256      VARCHAR(64),
    pdfGeneratedAt DATETIME(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_invoice_number UNIQUE (number),
    CONSTRAINT uk_invoice_order UNIQUE (orderId),
    INDEX idx_invoice_issued_at (issuedAt),
    INDEX idx_invoice_pdf_missing (pdfKey, issuedAt),
    CONSTRAINT fk_invoice_order FOREIGN KEY (orderId) REFERENCES orderTable (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;

-- 2026-12-17 — Credit notes (docs/invoices.md, TVA 2/2 lot B): one per accepted return.
ALTER TABLE returnRequestTable
    ADD COLUMN creditNoteUuid   BINARY(16)  NULL,
    ADD COLUMN creditNoteNumber VARCHAR(32) NULL;

CREATE TABLE creditNoteTable
(
    id              BIGINT         NOT NULL AUTO_INCREMENT,
    uuid            BINARY(16)     NOT NULL UNIQUE,
    version         BIGINT         NOT NULL,
    createdAt       DATETIME(6)    NOT NULL,
    updatedAt       DATETIME(6),

    number          VARCHAR(32)    NOT NULL,   -- AV-<year>-<id on 6 digits>, set right after the insert
    issuedAt        DATETIME(6)    NOT NULL,
    invoiceId       BIGINT         NOT NULL,
    invoiceNumber   VARCHAR(32)    NOT NULL,
    returnRequestId BIGINT         NOT NULL,
    returnUuid      BINARY(16)     NOT NULL,
    orderUuid       BINARY(16)     NOT NULL,
    orderDate       DATETIME(6)    NOT NULL,
    seller          JSON           NOT NULL,
    buyer           JSON           NOT NULL,
    invoiceLines    JSON           NOT NULL,
    discountLabel   VARCHAR(255),
    discountAmount  DECIMAL(19, 2) NOT NULL,
    totalExclTax    DECIMAL(19, 2) NOT NULL,
    totalVat        DECIMAL(19, 2) NOT NULL,
    totalInclTax    DECIMAL(19, 2) NOT NULL,
    currency        VARCHAR(3)     NOT NULL,
    vatBreakdown    JSON           NOT NULL,
    pdfKey          VARCHAR(255),
    pdfSha256       VARCHAR(64),
    pdfGeneratedAt  DATETIME(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_credit_note_number UNIQUE (number),
    CONSTRAINT uk_credit_note_return_request UNIQUE (returnRequestId),
    INDEX idx_credit_note_issued_at (issuedAt),
    INDEX idx_credit_note_pdf_missing (pdfKey, issuedAt),
    CONSTRAINT fk_credit_note_invoice FOREIGN KEY (invoiceId) REFERENCES invoiceTable (id) ON DELETE CASCADE,
    CONSTRAINT fk_credit_note_return_request FOREIGN KEY (returnRequestId) REFERENCES returnRequestTable (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;

-- ============================================================================================
-- TVA 2/2, lot C1 : bon d'achat gagné par un retour (docs/store-credit.md)
-- ============================================================================================
ALTER TABLE returnRequestTable
    ADD COLUMN refundMethod VARCHAR(20) NULL; -- CARD (null = CARD, retours antérieurs) | STORE_CREDIT

CREATE TABLE storeCreditTable
(
    id              BIGINT         NOT NULL AUTO_INCREMENT,
    uuid            BINARY(16)     NOT NULL,
    createdAt       DATETIME(6)    NOT NULL,
    updatedAt       DATETIME(6),
    version         BIGINT         NOT NULL,
    userId          BIGINT         NOT NULL,
    type            VARCHAR(20)    NOT NULL, -- CREDIT | EXPIRE | USE | RESTORE
    amount          DECIMAL(19, 2) NOT NULL, -- signé, TTC
    remainingAmount DECIMAL(19, 2),          -- CREDIT : reste non utilisé
    expiresAt       DATETIME(6),             -- CREDIT : fin de validité (12 mois)
    occurredAt      DATETIME(6)    NOT NULL,
    returnRequestId BIGINT,                  -- CREDIT : retour remboursé en bon d'achat
    orderId         BIGINT,                  -- USE / RESTORE : commande payée avec le bon
    lotId           BIGINT,                  -- EXPIRE / USE / RESTORE : lot concerné
    description     VARCHAR(255),
    PRIMARY KEY (id),
    CONSTRAINT uk_store_credit_uuid UNIQUE (uuid),
    CONSTRAINT uk_store_credit_return_request UNIQUE (returnRequestId),
    INDEX idx_store_credit_user_occurred (userId, occurredAt),
    INDEX idx_store_credit_lot_expiry (type, remainingAmount, expiresAt),
    INDEX idx_store_credit_order (orderId),
    CONSTRAINT fk_store_credit_user FOREIGN KEY (userId) REFERENCES userTable (id) ON DELETE CASCADE,
    CONSTRAINT fk_store_credit_return_request FOREIGN KEY (returnRequestId) REFERENCES returnRequestTable (id) ON DELETE SET NULL,
    CONSTRAINT fk_store_credit_order FOREIGN KEY (orderId) REFERENCES orderTable (id) ON DELETE SET NULL
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;

-- ============================================================================================
-- TVA 2/2, lot C2 : bon d'achat utilisé au paiement (docs/store-credit.md)
-- ============================================================================================
ALTER TABLE orderTable
    ADD COLUMN storeCreditAmount DECIMAL(19, 2) NULL; -- part du total payée par bon d'achat (null = 0)

ALTER TABLE invoiceTable
    ADD COLUMN paidByStoreCredit DECIMAL(19, 2) NULL; -- part payée par bon d'achat, imprimée sur la facture

-- ============================================================================================
-- TVA 2/2, lot C2b : retour d'une commande payée en partie par bon d'achat (docs/store-credit.md)
-- ============================================================================================
ALTER TABLE returnRequestTable
    ADD COLUMN storeCreditRestoredAmount DECIMAL(19, 2) NULL; -- part du remboursement rendue au bon d'achat de la commande (null = 0)

-- ============================================================================================
-- Retours 3/3 : suivi admin des remboursements abandonnés (docs/returns.md)
-- ============================================================================================
ALTER TABLE returnRequestTable
    ADD COLUMN manualRefundNote VARCHAR(500) NULL; -- remboursement réglé à la main par un admin (hors Stripe) : comment

-- ============================================================================================
-- refund.failed : remboursement accepté par Stripe puis échoué à la banque (docs/returns.md)
-- ============================================================================================
ALTER TABLE returnRequestTable
    ADD COLUMN refundGeneration INT NOT NULL DEFAULT 0; -- remboursements échoués après acceptation : série des clés d'idempotence suivantes (-r<n>)
-- paymentTable.idempotencyKey passe à VARCHAR(80) (suffixe -r<n>), voir la création de la table.
-- notificationTable (créée par Hibernate) : notificationType gagne RETURN_REFUND_FAILED. Une base de
-- dev existante garde l'ancien ENUM (ddl-auto=update ne le modifie pas) : la recréer, ou
--   ALTER TABLE notificationTable MODIFY notificationType ENUM(..., 'RETURN_REFUND_FAILED') NOT NULL;
