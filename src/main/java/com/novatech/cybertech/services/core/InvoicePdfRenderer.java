package com.novatech.cybertech.services.core;

import com.novatech.cybertech.entities.BillingDocumentEntity;

/**
 * Turns a frozen invoice or credit note into PDF bytes (Thymeleaf templates
 * {@code templates/pdf/invoice.html}, {@code templates/pdf/credit-note.html}).
 */
public interface InvoicePdfRenderer {

    byte[] render(BillingDocumentEntity document);
}
