package com.novatech.cybertech.utils;

import com.novatech.cybertech.entities.BillingDocumentEntity;

import java.util.UUID;

/**
 * Number of an invoice or a credit note: prefix, year of issue, database id on 6 digits
 * ({@code FA-2026-000042}). Unique and increasing; it can skip a value when an issuing transaction
 * rolls back (fine here: no real production, decision of 2026-12-17).
 */
public final class DocumentNumberUtils {

    private static final String NUMBER_FORMAT = "%s-%d-%06d";

    private DocumentNumberUtils() {
    }

    /**
     * Placeholder inserted with the document, replaced by {@link #numberOf} in the same
     * transaction once the id is known: unique (random UUID, 32 hex characters, the column
     * length), so the column keeps its NOT NULL and UNIQUE constraints.
     */
    public static String provisionalNumber() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /** Number of a document already inserted (its id is set). */
    public static String numberOf(final BillingDocumentEntity document) {
        return NUMBER_FORMAT.formatted(document.series().getPrefix(), document.getIssuedAt().getYear(), document.getId());
    }
}
