package com.novatech.cybertech.batch.job.core;

/**
 * Cron entry point of the store credit expiry. See {@code StoreCreditExpirationTasklet}.
 */
public interface StoreCreditExpirationJob {

    /** Launches the job when {@code cybertech.store-credit.expiration.job.activated} is true. */
    void startJob();
}
