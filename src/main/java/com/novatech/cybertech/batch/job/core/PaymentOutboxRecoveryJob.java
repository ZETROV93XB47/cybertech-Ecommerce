package com.novatech.cybertech.batch.job.core;

/**
 * Cron entry point of the payment-outbox recovery ({@code PaymentOutboxRecoveryTasklet}): applies
 * the Stripe payment outcomes the AFTER_COMMIT listener did not (crash, executor rejection,
 * failure) and recovers orders left unpaid although their payment succeeded. See
 * {@code docs/payment-outbox.md}.
 */
public interface PaymentOutboxRecoveryJob {

    /** Launches the recovery job when {@code cybertech.payment.outbox.job.activated} is true. */
    void startJob();
}
