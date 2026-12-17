package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.data.InvoicePdf;
import com.novatech.cybertech.dto.response.invoice.InvoiceResponseDto;
import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.entities.OrderEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Invoices of the orders (docs/invoices.md): issued when an order ships, frozen, PDF stored once.
 */
public interface InvoiceService {

    /**
     * Issues the invoice of {@code order} (its number, a copy of everything printed) and stamps
     * {@code invoiceUuid} / {@code invoiceNumber} on the order. Runs in the caller's transaction
     * (the shipping one). Idempotent: returns the existing invoice when the order already has one.
     * The PDF follows after commit.
     */
    InvoiceEntity issueForOrder(OrderEntity order);

    /**
     * Same as {@link #issueForOrder}, for an order shipped before invoices existed: the invoice
     * is dated today and says it was issued afterwards ({@code lateIssue}). Used when a return of
     * such an order is accepted, so that its credit note has an invoice to correct.
     */
    InvoiceEntity issueLateForOrder(OrderEntity order);

    /** The caller's invoices. */
    Page<InvoiceResponseDto> findMine(String keycloakId, Pageable pageable);

    /** Invoices issued from {@code from} to {@code to} included (each bound optional). */
    Page<InvoiceResponseDto> findAll(LocalDate from, LocalDate to, Pageable pageable);

    /**
     * The stored PDF of an invoice of the caller (any invoice for an admin).
     *
     * @throws com.novatech.cybertech.exceptions.InvoiceNotFoundException    unknown, or another user's invoice
     * @throws com.novatech.cybertech.exceptions.InvoicePdfNotReadyException the PDF is not stored yet
     */
    InvoicePdf getPdf(UUID invoiceUuid, String keycloakId, boolean admin);
}
