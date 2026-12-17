package com.novatech.cybertech.listener;

import com.novatech.cybertech.events.CreditNoteIssuedEvent;
import com.novatech.cybertech.events.InvoiceIssuedEvent;
import com.novatech.cybertech.services.core.InvoicePdfService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("InvoicePdfListener — renders the PDF after commit, never fails the shipping")
class InvoicePdfListenerTest {

    @Mock private InvoicePdfService invoicePdfService;
    @InjectMocks private InvoicePdfListener listener;

    @Test
    @DisplayName("renders and stores the PDF of the issued invoice")
    void rendersThePdf() {
        final UUID invoiceUuid = UUID.randomUUID();

        listener.onInvoiceIssued(new InvoiceIssuedEvent(invoiceUuid));

        verify(invoicePdfService).renderAndStore(invoiceUuid);
    }

    @Test
    @DisplayName("a rendering or storage failure is swallowed (INVOICE_PDF_JOB retries)")
    void swallowsFailures() {
        final UUID invoiceUuid = UUID.randomUUID();
        when(invoicePdfService.renderAndStore(invoiceUuid)).thenThrow(new IllegalStateException("S3 down"));

        assertThatNoException().isThrownBy(() -> listener.onInvoiceIssued(new InvoiceIssuedEvent(invoiceUuid)));
    }

    @Test
    @DisplayName("credit note: renders and stores its PDF; a failure is swallowed too")
    void creditNote() {
        final UUID creditNoteUuid = UUID.randomUUID();
        when(invoicePdfService.renderAndStoreCreditNote(creditNoteUuid)).thenThrow(new IllegalStateException("S3 down"));

        assertThatNoException().isThrownBy(() -> listener.onCreditNoteIssued(new CreditNoteIssuedEvent(creditNoteUuid)));
        verify(invoicePdfService).renderAndStoreCreditNote(creditNoteUuid);
    }
}
