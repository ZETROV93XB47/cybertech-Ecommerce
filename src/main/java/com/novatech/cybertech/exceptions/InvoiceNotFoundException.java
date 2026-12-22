package com.novatech.cybertech.exceptions;

/**
 * No invoice with this UUID for the caller (or at all). Mapped to 404 {@code INVOICE_NOT_FOUND}.
 */
public class InvoiceNotFoundException extends RuntimeException {
    public InvoiceNotFoundException(String message) {
        super(message);
    }

    public InvoiceNotFoundException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
