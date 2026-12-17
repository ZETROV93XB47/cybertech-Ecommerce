package com.novatech.cybertech.batch.job.core;

/**
 * Cron entry point of the product returns batch: the simulated transit of the approved returns
 * ({@code ReceiveApprovedReturnsTasklet}), the simulated inspection ({@code AutoInspectReturnsTasklet})
 * and the retries of the refunds ({@code RetryReturnRefundsTasklet}).
 */
public interface ReturnsUpdateJob {

    /** Launches the returns job when {@code cybertech.returns.job.activated} is true. */
    void startJob();
}
