package com.novatech.cybertech.exceptions;

/**
 * No credit note with this UUID for the caller (or at all). Mapped to 404 {@code CREDIT_NOTE_NOT_FOUND}.
 */
public class CreditNoteNotFoundException extends RuntimeException {
    public CreditNoteNotFoundException(String message) {
        super(message);
    }

    public CreditNoteNotFoundException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
