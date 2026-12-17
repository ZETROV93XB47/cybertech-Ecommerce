package com.novatech.cybertech.events;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

import java.util.UUID;

/**
 * Published in the transaction that issues an invoice: its PDF is rendered and stored after
 * commit ({@code InvoicePdfListener}).
 */
@Getter
public class InvoiceIssuedEvent extends ApplicationEvent {

    private final UUID invoiceUuid;

    public InvoiceIssuedEvent(final UUID invoiceUuid) {
        super(invoiceUuid);
        this.invoiceUuid = invoiceUuid;
    }
}
