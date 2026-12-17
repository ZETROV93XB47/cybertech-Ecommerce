package com.novatech.cybertech.services.core;

import java.util.UUID;

/**
 * Renders the PDF of an issued invoice once and stores it (private bucket), with its SHA-256.
 */
public interface InvoicePdfService {

    /**
     * Renders and stores the PDF of the invoice, unless it already has one.
     *
     * @return {@code true} when a PDF was stored by this call
     * @throws RuntimeException on a rendering or storage failure: the invoice keeps no PDF and
     *                          INVOICE_PDF_JOB tries again later
     */
    boolean renderAndStore(UUID invoiceUuid);
}
