package com.novatech.cybertech.config;

import com.novatech.cybertech.batch.task.*;
import lombok.RequiredArgsConstructor;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.transaction.PlatformTransactionManager;

import static com.novatech.cybertech.constants.CyberTechAppConstants.CLEAN_UP_EXPIRED_STOCK_JOB;
import static com.novatech.cybertech.constants.CyberTechAppConstants.GORSE_SYNC_JOB;
import static com.novatech.cybertech.constants.CyberTechAppConstants.INVOICE_PDF_JOB;
import static com.novatech.cybertech.constants.CyberTechAppConstants.KEYCLOAK_OUTBOX_RECONCILIATION_JOB;
import static com.novatech.cybertech.constants.CyberTechAppConstants.RECOMMENDATION_DIGEST_JOB;
import static com.novatech.cybertech.constants.CyberTechAppConstants.LOYALTY_POINTS_EXPIRATION_JOB;
import static com.novatech.cybertech.constants.CyberTechAppConstants.PAYMENT_OUTBOX_RECOVERY_JOB;
import static com.novatech.cybertech.constants.CyberTechAppConstants.STOCK_ALERT_JOB;
import static com.novatech.cybertech.constants.CyberTechAppConstants.STORE_CREDIT_EXPIRATION_JOB;
import static com.novatech.cybertech.constants.CyberTechAppConstants.REDELIVER_FAILED_NOTIFICATIONS_JOB;
import static com.novatech.cybertech.constants.CyberTechAppConstants.REPORT_FAILED_PAYMENT_AND_CANCELLED_ORDERS_JOB;
import static com.novatech.cybertech.constants.CyberTechAppConstants.RETURNS_UPDATE_JOB;

@Configuration
@RequiredArgsConstructor
public class BatchConfig {

    private static final String CANCEL_ALL_PENDING_ORDERS_BY_TIME_TASKLET = "CancelAllPendingOrdersByTimeTasklet";
    private static final String GET_ALL_FAILED_PAYMENTS_ORDER_TASKLET = "GetAllFailedPaymentOrderTasklet";
    private static final String SHIP_ALL_PAID_ORDERS_TASKLET = "ShipAllAwaitingShippingOrdersTasklet";
    private static final String CLEAN_UP_EXPIRED_STOCK_RESERVATIONS_TASKLET = "CleanUpExpiredStockReservationsTasklet";
    private static final String REDELIVER_FAILED_NOTIFICATIONS_TASKLET = "RedeliverFailedNotificationsTasklet";
    private static final String KEYCLOAK_OUTBOX_RECONCILIATION_TASKLET = "KeycloakOutboxReconciliationTasklet";
    private static final String GORSE_SYNC_TASKLET = "GorseSyncTasklet";
    private static final String RECOMMENDATION_DIGEST_TASKLET = "RecommendationDigestTasklet";
    private static final String STOCK_ALERT_TASKLET = "StockAlertTasklet";
    private static final String DELIVER_SHIPPED_ORDERS_TASKLET = "DeliverShippedOrdersTasklet";
    private static final String LOYALTY_POINTS_EXPIRATION_TASKLET = "LoyaltyPointsExpirationTasklet";
    private static final String RECEIVE_APPROVED_RETURNS_TASKLET = "ReceiveApprovedReturnsTasklet";
    private static final String AUTO_INSPECT_RETURNS_TASKLET = "AutoInspectReturnsTasklet";
    private static final String RETRY_RETURN_REFUNDS_TASKLET = "RetryReturnRefundsTasklet";
    private static final String PAYMENT_OUTBOX_RECOVERY_TASKLET = "PaymentOutboxRecoveryTasklet";
    private static final String INVOICE_PDF_RECOVERY_TASKLET = "InvoicePdfRecoveryTasklet";
    private static final String STORE_CREDIT_EXPIRATION_TASKLET = "StoreCreditExpirationTasklet";

    private final JobRepository jobRepository;
    private final PlatformTransactionManager platformTransactionManager;

    private final OrdersSummaryReportListener ordersSummaryReportListener;
    private final GetAllFailedPaymentOrderTasklet getAllFailedPaymentOrderTasklet;
    private final CancelAllPendingOrdersByTimeTasklet cancelAllPendingOrdersByTimeTasklet;
    private final ShipAllPaidOrdersTasklet shipAllPaidOrdersTasklet;
    private final CleanUpExpiredStockReservationsTasklet cleanUpExpiredStockReservationsTasklet;
    private final RedeliverFailedNotificationsTasklet redeliverFailedNotificationsTasklet;
    private final KeycloakOutboxReconciliationTasklet keycloakOutboxReconciliationTasklet;
    private final GorseSyncTasklet gorseSyncTasklet;
    private final RecommendationDigestTasklet recommendationDigestTasklet;
    private final StockAlertTasklet stockAlertTasklet;
    private final DeliverShippedOrdersTasklet deliverShippedOrdersTasklet;
    private final LoyaltyPointsExpirationTasklet loyaltyPointsExpirationTasklet;
    private final ReceiveApprovedReturnsTasklet receiveApprovedReturnsTasklet;
    private final AutoInspectReturnsTasklet autoInspectReturnsTasklet;
    private final RetryReturnRefundsTasklet retryReturnRefundsTasklet;
    private final PaymentOutboxRecoveryTasklet paymentOutboxRecoveryTasklet;
    private final InvoicePdfRecoveryTasklet invoicePdfRecoveryTasklet;
    private final StoreCreditExpirationTasklet storeCreditExpirationTasklet;

    @Value("${cybertech.scheduler.pool-size:4}")
    private int schedulerPoolSize;


    @Bean(REPORT_FAILED_PAYMENT_AND_CANCELLED_ORDERS_JOB)
    public Job reportFailedOrders() {

        final Step getAllFailedPaymentOrderStep = getAllFailedPaymentOrder();
        final Step cancelAllPendingOrdersByTime = cancelAllPendingOrdersByTime();
        final Step shipAllAwaitingShippingOrders = shipAllAwaitingShippingOrders();
        final Step deliverShippedOrders = deliverShippedOrders();

        return new JobBuilder(REPORT_FAILED_PAYMENT_AND_CANCELLED_ORDERS_JOB, jobRepository)
                .start(getAllFailedPaymentOrderStep)
                .next(cancelAllPendingOrdersByTime)
                .next(shipAllAwaitingShippingOrders)
                .next(deliverShippedOrders)
                .listener(ordersSummaryReportListener)
                .build();
    }


    @Bean(CLEAN_UP_EXPIRED_STOCK_JOB)
    public Job cleanUpExpiredStockJob() {
        return new JobBuilder(CLEAN_UP_EXPIRED_STOCK_JOB, jobRepository)
                .start(cleanUpExpiredStockReservationsStep())
                .build();
    }

    @Bean(GET_ALL_FAILED_PAYMENTS_ORDER_TASKLET)
    public Step getAllFailedPaymentOrder() {
        return new StepBuilder(GET_ALL_FAILED_PAYMENTS_ORDER_TASKLET, jobRepository)
                .tasklet(getAllFailedPaymentOrderTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(CANCEL_ALL_PENDING_ORDERS_BY_TIME_TASKLET)
    public Step cancelAllPendingOrdersByTime() {
        return new StepBuilder(CANCEL_ALL_PENDING_ORDERS_BY_TIME_TASKLET, jobRepository)
                .tasklet(cancelAllPendingOrdersByTimeTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(SHIP_ALL_PAID_ORDERS_TASKLET)
    public Step shipAllAwaitingShippingOrders() {
        return new StepBuilder(SHIP_ALL_PAID_ORDERS_TASKLET, jobRepository)
                .tasklet(shipAllPaidOrdersTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(CLEAN_UP_EXPIRED_STOCK_RESERVATIONS_TASKLET)
    public Step cleanUpExpiredStockReservationsStep() {
        return new StepBuilder(CLEAN_UP_EXPIRED_STOCK_RESERVATIONS_TASKLET, jobRepository)
                .tasklet(cleanUpExpiredStockReservationsTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(REDELIVER_FAILED_NOTIFICATIONS_JOB)
    public Job redeliverFailedNotificationsJob() {
        return new JobBuilder(REDELIVER_FAILED_NOTIFICATIONS_JOB, jobRepository)
                .start(redeliverFailedNotificationsStep())
                .build();
    }

    @Bean(REDELIVER_FAILED_NOTIFICATIONS_TASKLET)
    public Step redeliverFailedNotificationsStep() {
        return new StepBuilder(REDELIVER_FAILED_NOTIFICATIONS_TASKLET, jobRepository)
                .tasklet(redeliverFailedNotificationsTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(KEYCLOAK_OUTBOX_RECONCILIATION_JOB)
    public Job keycloakOutboxReconciliationJob() {
        return new JobBuilder(KEYCLOAK_OUTBOX_RECONCILIATION_JOB, jobRepository)
                .start(keycloakOutboxReconciliationStep())
                .build();
    }

    @Bean(KEYCLOAK_OUTBOX_RECONCILIATION_TASKLET)
    public Step keycloakOutboxReconciliationStep() {
        return new StepBuilder(KEYCLOAK_OUTBOX_RECONCILIATION_TASKLET, jobRepository)
                .tasklet(keycloakOutboxReconciliationTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(GORSE_SYNC_JOB)
    public Job gorseSyncJob() {
        return new JobBuilder(GORSE_SYNC_JOB, jobRepository)
                .start(gorseSyncStep())
                .build();
    }

    @Bean(GORSE_SYNC_TASKLET)
    public Step gorseSyncStep() {
        return new StepBuilder(GORSE_SYNC_TASKLET, jobRepository)
                .tasklet(gorseSyncTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(RECOMMENDATION_DIGEST_JOB)
    public Job recommendationDigestJob() {
        return new JobBuilder(RECOMMENDATION_DIGEST_JOB, jobRepository)
                .start(recommendationDigestStep())
                .build();
    }

    @Bean(RECOMMENDATION_DIGEST_TASKLET)
    public Step recommendationDigestStep() {
        return new StepBuilder(RECOMMENDATION_DIGEST_TASKLET, jobRepository)
                .tasklet(recommendationDigestTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(DELIVER_SHIPPED_ORDERS_TASKLET)
    public Step deliverShippedOrders() {
        return new StepBuilder(DELIVER_SHIPPED_ORDERS_TASKLET, jobRepository)
                .tasklet(deliverShippedOrdersTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(LOYALTY_POINTS_EXPIRATION_JOB)
    public Job loyaltyPointsExpirationJob() {
        return new JobBuilder(LOYALTY_POINTS_EXPIRATION_JOB, jobRepository)
                .start(loyaltyPointsExpirationStep())
                .build();
    }

    @Bean(LOYALTY_POINTS_EXPIRATION_TASKLET)
    public Step loyaltyPointsExpirationStep() {
        return new StepBuilder(LOYALTY_POINTS_EXPIRATION_TASKLET, jobRepository)
                .tasklet(loyaltyPointsExpirationTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(STORE_CREDIT_EXPIRATION_JOB)
    public Job storeCreditExpirationJob() {
        return new JobBuilder(STORE_CREDIT_EXPIRATION_JOB, jobRepository)
                .start(storeCreditExpirationStep())
                .build();
    }

    @Bean(STORE_CREDIT_EXPIRATION_TASKLET)
    public Step storeCreditExpirationStep() {
        return new StepBuilder(STORE_CREDIT_EXPIRATION_TASKLET, jobRepository)
                .tasklet(storeCreditExpirationTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(INVOICE_PDF_JOB)
    public Job invoicePdfJob() {
        return new JobBuilder(INVOICE_PDF_JOB, jobRepository)
                .start(invoicePdfRecoveryStep())
                .build();
    }

    @Bean(INVOICE_PDF_RECOVERY_TASKLET)
    public Step invoicePdfRecoveryStep() {
        return new StepBuilder(INVOICE_PDF_RECOVERY_TASKLET, jobRepository)
                .tasklet(invoicePdfRecoveryTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(STOCK_ALERT_JOB)
    public Job stockAlertJob() {
        return new JobBuilder(STOCK_ALERT_JOB, jobRepository)
                .start(stockAlertStep())
                .build();
    }

    @Bean(STOCK_ALERT_TASKLET)
    public Step stockAlertStep() {
        return new StepBuilder(STOCK_ALERT_TASKLET, jobRepository)
                .tasklet(stockAlertTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(RETURNS_UPDATE_JOB)
    public Job returnsUpdateJob() {
        return new JobBuilder(RETURNS_UPDATE_JOB, jobRepository)
                .start(receiveApprovedReturnsStep())
                .next(autoInspectReturnsStep())
                .next(retryReturnRefundsStep())
                .build();
    }

    @Bean(RECEIVE_APPROVED_RETURNS_TASKLET)
    public Step receiveApprovedReturnsStep() {
        return new StepBuilder(RECEIVE_APPROVED_RETURNS_TASKLET, jobRepository)
                .tasklet(receiveApprovedReturnsTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(AUTO_INSPECT_RETURNS_TASKLET)
    public Step autoInspectReturnsStep() {
        return new StepBuilder(AUTO_INSPECT_RETURNS_TASKLET, jobRepository)
                .tasklet(autoInspectReturnsTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(RETRY_RETURN_REFUNDS_TASKLET)
    public Step retryReturnRefundsStep() {
        return new StepBuilder(RETRY_RETURN_REFUNDS_TASKLET, jobRepository)
                .tasklet(retryReturnRefundsTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean(PAYMENT_OUTBOX_RECOVERY_JOB)
    public Job paymentOutboxRecoveryJob() {
        return new JobBuilder(PAYMENT_OUTBOX_RECOVERY_JOB, jobRepository)
                .start(paymentOutboxRecoveryStep())
                .build();
    }

    @Bean(PAYMENT_OUTBOX_RECOVERY_TASKLET)
    public Step paymentOutboxRecoveryStep() {
        return new StepBuilder(PAYMENT_OUTBOX_RECOVERY_TASKLET, jobRepository)
                .tasklet(paymentOutboxRecoveryTasklet, platformTransactionManager)
                .allowStartIfComplete(true)
                .build();
    }

    @Bean
    public TaskScheduler taskScheduler() {
        // Concurrency headroom across the independent @Scheduled jobs, not a substitute for
        // per-job exclusivity — that's already ShedLock's responsibility (RedisConfig).
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(schedulerPoolSize);
        scheduler.setThreadNamePrefix("scheduler-");
        return scheduler;
    }


}
