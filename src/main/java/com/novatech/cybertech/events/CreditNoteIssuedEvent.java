package com.novatech.cybertech.events;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

import java.util.UUID;

/**
 * Published in the transaction that issues a credit note (acceptance of a return): its PDF is rendered and stored after
 * commit ({@code InvoicePdfListener}).
 */
@Getter
public class CreditNoteIssuedEvent extends ApplicationEvent {

    private final UUID creditNoteUuid;

    public CreditNoteIssuedEvent(final UUID creditNoteUuid) {
        super(creditNoteUuid);
        this.creditNoteUuid = creditNoteUuid;
    }
}
