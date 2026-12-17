package com.novatech.cybertech.batch.job.core;

/**
 * Cron entry point of the invoice PDF recovery. See {@code InvoicePdfRecoveryTasklet}.
 */
public interface InvoicePdfJob {

    /** Launches INVOICE_PDF_JOB when {@code cybertech.invoice.pdf-job.activated} is true. */
    void startJob();
}
