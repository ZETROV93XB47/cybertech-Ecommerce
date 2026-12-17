package com.novatech.cybertech.entities.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Numbering series of the accounting documents. Each series restarts every year:
 * {@code FA-2026-000001}, {@code AV-2026-000001} (see {@code DocumentNumberService}).
 */
@Getter
@RequiredArgsConstructor
public enum DocumentSeries {
    /** Invoices, issued when an order ships. */
    INVOICE("FA"),
    /** Credit notes, issued when a return is accepted (lot B). */
    CREDIT_NOTE("AV");

    /** Prefix of the numbers of the series. */
    private final String prefix;
}
