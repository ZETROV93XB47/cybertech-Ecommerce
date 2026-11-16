package com.novatech.cybertech.batch.job.core;

/**
 * Cron entry point of the loyalty points expiry. See {@code LoyaltyPointsExpirationTasklet}.
 */
public interface LoyaltyPointsExpirationJob {

    /** Launches the job when {@code cybertech.loyalty.expiration.job.activated} is true. */
    void startJob();
}
