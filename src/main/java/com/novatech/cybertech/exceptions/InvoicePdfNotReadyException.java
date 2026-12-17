package com.novatech.cybertech.exceptions;

/**
 * The invoice exists but its PDF is not stored yet (rendered after commit, retried by
 * INVOICE_PDF_JOB). Mapped to 409 {@code INVOICE_PDF_NOT_READY}.
 */
public class InvoicePdfNotReadyException extends RuntimeException {
    public InvoicePdfNotReadyException(String message) {
        super(message);
    }

    public InvoicePdfNotReadyException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
