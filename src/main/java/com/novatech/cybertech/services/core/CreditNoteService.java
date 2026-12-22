package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.data.InvoicePdf;
import com.novatech.cybertech.dto.data.ReturnRefund;
import com.novatech.cybertech.dto.response.creditnote.CreditNoteResponseDto;
import com.novatech.cybertech.entities.CreditNoteEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/** Credit notes of the accepted returns (docs/invoices.md): frozen, PDF stored once. */
public interface CreditNoteService {

    /**
     * Issues the credit note of an accepted return and stamps {@code creditNoteUuid} /
     * {@code creditNoteNumber} on it. Runs in the caller's transaction (the acceptance one). The
     * order's invoice is issued first, as a late invoice, when the order has none (shipped before
     * invoices existed). Idempotent: returns the existing credit note of the return. The PDF
     * follows after commit.
     *
     * @param refund what the return refunds, as frozen on it by the acceptance
     */
    CreditNoteEntity issueForReturn(OrderEntity order, ReturnRequestEntity returnRequest, ReturnRefund refund);

    /** The caller's credit notes. */
    Page<CreditNoteResponseDto> findMine(String keycloakId, Pageable pageable);

    /**
     * The stored PDF of a credit note of the caller (any credit note for an admin).
     *
     * @throws com.novatech.cybertech.exceptions.CreditNoteNotFoundException  unknown, or another user's credit note
     * @throws com.novatech.cybertech.exceptions.InvoicePdfNotReadyException the PDF is not stored yet
     */
    InvoicePdf getPdf(UUID creditNoteUuid, String keycloakId, boolean admin);
}
