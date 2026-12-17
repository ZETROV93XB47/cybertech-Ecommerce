package com.novatech.cybertech.services.core;

import com.novatech.cybertech.entities.enums.DocumentSeries;

/**
 * Gapless numbers of the accounting documents (invoices, credit notes).
 */
public interface DocumentNumberService {

    /**
     * Next number of {@code series} for {@code year}, e.g. {@code FA-2026-000042}.
     *
     * <p>Must run inside the transaction that saves the document: the counter row stays locked
     * until that transaction ends, and a rollback gives the number back, so the series never has
     * a gap. Documents of one series are therefore numbered one at a time.
     */
    String nextNumber(DocumentSeries series, int year);
}
