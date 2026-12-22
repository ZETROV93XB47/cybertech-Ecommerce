package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.data.InvoicePdf;
import com.novatech.cybertech.entities.BillingDocumentEntity;

import java.util.UUID;

/**
 * PDF of the invoices and credit notes: rendered once, stored in the private bucket with its
 * SHA-256, then served as stored.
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

    /** Same as {@link #renderAndStore(UUID)} for a credit note. */
    boolean renderAndStoreCreditNote(UUID creditNoteUuid);

    /**
     * The stored PDF of {@code document}, named after its number.
     *
     * @throws com.novatech.cybertech.exceptions.InvoicePdfNotReadyException the PDF is not stored yet
     */
    InvoicePdf download(BillingDocumentEntity document);
}
