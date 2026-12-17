package com.novatech.cybertech.services.core;

import com.novatech.cybertech.entities.InvoiceEntity;

/**
 * Turns a frozen invoice into PDF bytes (Thymeleaf template {@code templates/pdf/invoice.html}).
 */
public interface InvoicePdfRenderer {

    byte[] render(InvoiceEntity invoice);
}
