package com.novatech.cybertech.constants;

import com.novatech.cybertech.entities.enums.OrderStatus;

import java.math.BigDecimal;
import java.util.Set;

public class CyberTechAppConstants {

    public static final String API_BASE_PATH = "/api/v1";

    public static final String USER_CRUD_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/user";
    public static final String PRODUCT_CRUD_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/product";
    public static final String CART_CRUD_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/cart";
    public static final String USER_MANAGEMENT_ADMIN_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/admin/user";
    public static final String PRODUCT_MANAGEMENT_ADMIN_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/admin/management/product";
    public static final String REVIEW_CRUD_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/review";
    public static final String BANK_CARD_CRUD_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/bank-card";
    /** Admin-only bank-card back-office. Mirrors the USER_MANAGEMENT_ADMIN_CONTROLLER_BASE_PATH convention. */
    public static final String BANK_CARD_ADMIN_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/admin/bank-card";
    public static final String USER_WISHLIST_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/wishlist";
    public static final String STOCK_ALERT_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/stock-alerts";
    public static final String LOYALTY_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/loyalty";
    public static final String USER_EVENT_INGESTION_BASE_PATH = API_BASE_PATH + "/events";
    public static final String RECOMMENDATION_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/recommendations";
    public static final String STRIPE_WEBHOOKS_BASE_PATH = API_BASE_PATH + "/webhooks/stripe";

    public static final String ORDER_MANAGEMENT_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/management/order";

    /**
     * Frontend-gap #2 — admin-side paginated order listing controller base path.
     * Mirrors the {@code USER_MANAGEMENT_ADMIN_CONTROLLER_BASE_PATH} convention.
     */
    public static final String ORDER_MANAGEMENT_ADMIN_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/admin/management/order";

    public static final String DISCOUNT_ADMIN_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/admin/discounts";
    public static final String DISCOUNT_PUBLIC_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/discounts";
    public static final String SHIPPING_PUBLIC_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/shipping";
    public static final String PUSH_NOTIFICATION_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/notifications/push";
    public static final String RETURN_REQUEST_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/returns";
    public static final String RETURN_REQUEST_ADMIN_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/admin/returns";
    public static final String INVOICE_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/invoices";
    public static final String INVOICE_ADMIN_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/admin/invoices";
    public static final String CREDIT_NOTE_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/credit-notes";
    public static final String STORE_CREDIT_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/store-credit";

    /**
     * Reserved {@code discountKey} meaning "no discount applied" — the only campaign
     * {@link com.novatech.cybertech.config.DiscountCampaignInitializer} guarantees exists, and the
     * value {@code OrderPlacingRequestDto}/{@code PriceCalculationRequestDto} default to. Every
     * other {@code discountKey} is a free-form identifier the admin chooses when creating a
     * campaign via {@code DiscountCampaignAdminService#create} — no code change/redeploy needed.
     */
    public static final String NO_DISCOUNT_KEY = "NO_DISCOUNT";

    /**
     * VAT rate (percent) of a product category when none is set: the French standard rate. Also
     * the SQL default of {@code productCategorySchemaTable.vatRate} ({@link #DEFAULT_VAT_RATE_SQL}).
     */
    public static final BigDecimal DEFAULT_VAT_RATE = new BigDecimal("20.00");
    /** {@link #DEFAULT_VAT_RATE} as the compile-time constant a {@code @ColumnDefault} needs. */
    public static final String DEFAULT_VAT_RATE_SQL = "20.00";

    public static final String PRODUCT_CATEGORY_SCHEMA_ADMIN_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/admin/product-category-schemas";
    public static final String PRODUCT_CATEGORY_SCHEMA_CONTROLLER_BASE_PATH = API_BASE_PATH + "/services/product-category-schemas";

    public static final String ORDER_SUMMARY_REPORT_JOB = "ORDER_SUMMARY_REPORT_JOB";

    public static final String NO_ORDERS_TO_CANCEL = "NO_ORDERS_TO_CANCEL";
    public static final String PENDING_ORDERS_MAP_BY_USER_EMAIL = "PENDING_ORDERS_MAP_BY_USER_EMAIL";
    public static final String FAILED_PAYMENT_ORDERS_MAP_BY_USERS = "FAILED_PAYMENT_ORDERS_MAP_BY_USERS";
    public static final String NO_FAILED_PAYMENT_ORDER_FOUND = "NO_FAILED_PAYMENT_ORDER_FOUND";

    public static final String REPORT_FAILED_PAYMENT_AND_CANCELLED_ORDERS_JOB =  "REPORT_FAILED_PAYMENT_AND_CANCELLED_ORDERS_JOB";
    public static final String CLEAN_UP_EXPIRED_STOCK_JOB = "CLEAN_UP_EXPIRED_STOCK_JOB";
    public static final String REDELIVER_FAILED_NOTIFICATIONS_JOB = "REDELIVER_FAILED_NOTIFICATIONS_JOB";
    public static final String KEYCLOAK_OUTBOX_RECONCILIATION_JOB = "KEYCLOAK_OUTBOX_RECONCILIATION_JOB";
    public static final String GORSE_SYNC_JOB = "GORSE_SYNC_JOB";
    public static final String RECOMMENDATION_DIGEST_JOB = "RECOMMENDATION_DIGEST_JOB";
    public static final String STOCK_ALERT_JOB = "STOCK_ALERT_JOB";
    public static final String LOYALTY_POINTS_EXPIRATION_JOB = "LOYALTY_POINTS_EXPIRATION_JOB";
    /** Product returns: simulated transit, auto-inspection, refund retries (docs/returns.md). */
    public static final String RETURNS_UPDATE_JOB = "RETURNS_UPDATE_JOB";
    /** Stripe payment outcomes left PENDING in the payment outbox + orders stuck unpaid (PaymentOutboxRecoveryTasklet). */
    public static final String PAYMENT_OUTBOX_RECOVERY_JOB = "PAYMENT_OUTBOX_RECOVERY_JOB";
    /** Invoices issued without their PDF (rendering or S3 failed after commit): InvoicePdfRecoveryTasklet (docs/invoices.md). */
    public static final String INVOICE_PDF_JOB = "INVOICE_PDF_JOB";
    public static final String STORE_CREDIT_EXPIRATION_JOB = "STORE_CREDIT_EXPIRATION_JOB";
    /** discountKey of an order paid with a loyalty reward: this prefix + the tier key (LOYALTY_GOLD). */
    public static final String LOYALTY_REWARD_DISCOUNT_KEY_PREFIX = "LOYALTY_";
    public static final String DISCOUNT_CAMPAIGNS_CACHE = "discountCampaigns";
    /** Redis cache of the best-seller ranking (BestSellerRankingServiceImp), TTL cybertech.best-sellers.cache.ttl-seconds. */
    public static final String BEST_SELLERS_CACHE = "bestSellers";
    /** Orders whose items are actually sold (paid, not canceled / refunded / returned): best-seller rank, products already bought. */
    public static final Set<OrderStatus> SOLD_ORDER_STATUSES =
            Set.of(OrderStatus.PAID, OrderStatus.AWAITING_SHIPPING, OrderStatus.SHIPPED, OrderStatus.DELIVERED);


    public static final String APP_API_VERSION = "1.0";

    public static final String APPLICATION_ASYNC_TASK_EXECUTOR = "applicationAsyncTaskExecutor";

    public static final String RESERVATION_KEY_PREFIX = "reservation:order:";

    /** Redis Pub/Sub channel used to fan out cache invalidation across instances when an admin
     *  writes a {@code ProductCategorySchemaEntity} row — both the publisher (admin service) and
     *  every subscriber instance ({@code ProductCategorySchemaCacheInvalidationListener}) must
     *  use this exact string. */
    public static final String PRODUCT_CATEGORY_SCHEMA_CHANGED_CHANNEL = "schema:category:changed";

    // Shared JSON response-body keys for the user register / register-auto endpoints (extracted
    // here so the same semantic literals are not duplicated across UserManagementController and
    // UserManagementAdminController — see CLAUDE.md "constantes obligatoires").
    public static final String RESPONSE_KEY_ID = "id";
    public static final String RESPONSE_KEY_KEYCLOAK_ID = "keycloakId";
    public static final String RESPONSE_KEY_EMAIL = "email";
    public static final String RESPONSE_KEY_USERNAME = "username";

    // Pagination defaults. Used by @PageableDefault — the global hard cap lives in application.properties
    // (spring.data.web.pageable.max-page-size). Per-endpoint size defaults are per-resource for UX.
    public static final int DEFAULT_PAGE_SIZE_ADMIN = 20;
    public static final int DEFAULT_PAGE_SIZE_BANK_CARD = 10;
    public static final int DEFAULT_PAGE_SIZE_WISHLIST = 20;
    public static final int DEFAULT_PAGE_SIZE_STOCK_ALERT = 20;
    public static final int DEFAULT_PAGE_SIZE_LOYALTY_HISTORY = 20;
    public static final int DEFAULT_PAGE_SIZE_STORE_CREDIT_HISTORY = 20;
    public static final int DEFAULT_PAGE_SIZE_RETURNS = 20;
    public static final String RETURNS_DEFAULT_SORT_FIELD = "requestedAt";
    /** Default sort of the admin list of failed return refunds: oldest acceptance first. */
    public static final String RETURN_REFUND_FAILURES_SORT_FIELD = "acceptedAt";
    public static final int DEFAULT_PAGE_SIZE_INVOICES = 20;
    public static final String INVOICES_DEFAULT_SORT_FIELD = "issuedAt";
    /** Idempotency key (refund row and Stripe) of the refund of a return: this prefix + the return uuid (ReturnRefundUtils). */
    public static final String RETURN_REFUND_IDEMPOTENCY_KEY_PREFIX = "return-";
    public static final int DEFAULT_PAGE_SIZE_BEST_SELLERS = 15;
    // Default page size of GET /review/product/{productUuid} (public reviews of a product page).
    public static final int DEFAULT_PAGE_SIZE_PRODUCT_REVIEWS = 10;
    public static final int DEFAULT_PAGE_SIZE_MY_REVIEWS = 10;
    // ProductSearchRequestDto carries page/size in its JSON body instead of a Spring Pageable
    // (search also carries filter criteria), so it can't use @PageableDefault — applied as a plain
    // field initializer on the DTO instead, same default value convention as the other resources.
    public static final int DEFAULT_PAGE_SIZE_PRODUCT_SEARCH = 20;
    // Most values one catalog facet (brands, or one attribute) lists on POST /product/search/facets.
    public static final int FACET_MAX_VALUES = 50;
    // Time zone of the shipping cut-off times and of the indicative delivery dates.
    public static final String SHIPPING_TIME_ZONE = "Europe/Paris";
    public static final int DEFAULT_RECOMMENDATION_COUNT = 10;
    // Upper bound on the uuids of one GET /product/availability call — a catalog page (max 100 items,
    // see max-page-size) is split by the front; 50 keeps the IN (...) query and the URL short.
    public static final int MAX_AVAILABILITY_BATCH_SIZE = 50;
    public static final String DEFAULT_SORT_FIELD = "createdAt";

    // Recommendation signals (UserEvent) written by the backend. A review rated >= POSITIVE is a
    // positive signal, <= NEGATIVE a negative one; the rating in between produces nothing.
    public static final int REVIEW_POSITIVE_RATING_THRESHOLD = 4;
    public static final int REVIEW_NEGATIVE_RATING_THRESHOLD = 2;
    // UserEvent.sessionId is required: events written by the backend carry this technical id.
    public static final String USER_EVENT_SERVER_SESSION_ID = "server";
    public static final String USER_EVENT_METADATA_CATEGORY = "category";
    public static final String USER_EVENT_METADATA_BRAND = "brand";
    public static final String USER_EVENT_METADATA_PRICE = "price";
    public static final String USER_EVENT_METADATA_ORDER_UUID = "orderUuid";
    // Most events of one POST /events/consume-events call (the front groups a page's signals).
    public static final int USER_EVENT_BATCH_MAX_SIZE = 50;
    // Stripe metadata key carrying our order uuid, set on every PaymentIntent this application creates.
    public static final String STRIPE_METADATA_ORDER_UUID = "order_uuid";
}
