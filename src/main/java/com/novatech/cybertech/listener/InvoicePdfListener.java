package com.novatech.cybertech.listener;

import com.novatech.cybertech.events.InvoiceIssuedEvent;
import com.novatech.cybertech.services.core.InvoicePdfService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Renders and stores the PDF of an invoice once its issue (in the shipping transaction) is
 * committed. Never throws: a failure is logged and INVOICE_PDF_JOB renders it later, so the
 * shipping step is never affected by the PDF.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InvoicePdfListener {

    private final InvoicePdfService invoicePdfService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onInvoiceIssued(final InvoiceIssuedEvent event) {
        try {
            invoicePdfService.renderAndStore(event.getInvoiceUuid());
        } catch (Exception e) {
            log.warn("PDF of invoice {} not stored, INVOICE_PDF_JOB will try again: {}", event.getInvoiceUuid(), e.getMessage());
        }
    }
}
