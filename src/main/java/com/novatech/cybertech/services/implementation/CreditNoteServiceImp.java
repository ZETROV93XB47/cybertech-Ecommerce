package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.config.InvoiceProperties;
import com.novatech.cybertech.dto.data.InvoicePdf;
import com.novatech.cybertech.dto.data.ReturnRefund;
import com.novatech.cybertech.dto.response.creditnote.CreditNoteResponseDto;
import com.novatech.cybertech.entities.CreditNoteEntity;
import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import com.novatech.cybertech.events.CreditNoteIssuedEvent;
import com.novatech.cybertech.exceptions.CreditNoteNotFoundException;
import com.novatech.cybertech.mappers.entity.CreditNoteMapper;
import com.novatech.cybertech.repositories.CreditNoteRepository;
import com.novatech.cybertech.repositories.InvoiceRepository;
import com.novatech.cybertech.services.core.CreditNoteService;
import com.novatech.cybertech.services.core.InvoicePdfService;
import com.novatech.cybertech.services.core.InvoiceService;
import com.novatech.cybertech.utils.DocumentNumberUtils;
import com.novatech.cybertech.utils.InvoiceSnapshotUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * See {@link CreditNoteService}. Nothing is recomputed: the amounts are the ones the acceptance
 * froze on the return ({@link ReturnRefund}), the buyer is the invoice's.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CreditNoteServiceImp implements CreditNoteService {

    private final CreditNoteRepository creditNoteRepository;
    private final InvoiceRepository invoiceRepository;
    private final InvoiceService invoiceService;
    private final InvoiceProperties invoiceProperties;
    private final CreditNoteMapper creditNoteMapper;
    private final InvoicePdfService invoicePdfService;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public CreditNoteEntity issueForReturn(final OrderEntity order, final ReturnRequestEntity returnRequest, final ReturnRefund refund) {
        final Optional<CreditNoteEntity> existing = creditNoteRepository.findByReturnRequest_Id(returnRequest.getId());
        if (existing.isPresent()) {
            log.info("Return {} already has credit note {}", returnRequest.getUuid(), existing.get().getNumber());
            return existing.get();
        }
        final InvoiceEntity invoice = invoiceRepository.findByOrder_Id(order.getId())
                .orElseGet(() -> invoiceService.issueLateForOrder(order));
        final List<VatBreakdownLine> vatBreakdown = refund.vat().breakdown();
        final CreditNoteEntity draft = CreditNoteEntity.builder()
                .number(DocumentNumberUtils.provisionalNumber())
                .issuedAt(LocalDateTime.now())
                .invoice(invoice)
                .invoiceNumber(invoice.getNumber())
                .returnRequest(returnRequest)
                .returnUuid(returnRequest.getUuid())
                .orderUuid(order.getUuid())
                .orderDate(order.getOrderDate())
                .seller(InvoiceSnapshotUtils.sellerOf(invoiceProperties.getSeller()))
                .buyer(invoice.getBuyer())
                .lines(InvoiceSnapshotUtils.creditNoteLinesOf(order, refund))
                .discountAmount(BigDecimal.ZERO)
                .totalExclTax(InvoiceSnapshotUtils.sumOf(vatBreakdown, VatBreakdownLine::taxableAmount))
                .totalVat(InvoiceSnapshotUtils.sumOf(vatBreakdown, VatBreakdownLine::vatAmount))
                .totalInclTax(refund.refundAmount())
                .currency(invoice.getCurrency())
                .vatBreakdown(vatBreakdown)
                .build();
        // IDENTITY id: the insert happens here, then the number (built from the id) is updated.
        final CreditNoteEntity creditNote = creditNoteRepository.save(draft);
        creditNote.setNumber(DocumentNumberUtils.numberOf(creditNote));
        returnRequest.setCreditNoteUuid(creditNote.getUuid());
        returnRequest.setCreditNoteNumber(creditNote.getNumber());
        eventPublisher.publishEvent(new CreditNoteIssuedEvent(creditNote.getUuid()));
        log.info("Credit note {} issued for return {} (invoice {}): {} {} incl. VAT ({} VAT)", creditNote.getNumber(),
                returnRequest.getUuid(), invoice.getNumber(), creditNote.getTotalInclTax(), creditNote.getCurrency(), creditNote.getTotalVat());
        return creditNote;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CreditNoteResponseDto> findMine(final String keycloakId, final Pageable pageable) {
        return creditNoteRepository.findByOwnerKeycloakId(keycloakId, pageable).map(creditNoteMapper::toResponseDto);
    }

    @Override
    @Transactional(readOnly = true)
    public InvoicePdf getPdf(final UUID creditNoteUuid, final String keycloakId, final boolean admin) {
        final CreditNoteEntity creditNote = creditNoteRepository.findByUuid(creditNoteUuid)
                .filter(found -> admin || creditNoteRepository.findOwnerKeycloakId(creditNoteUuid)
                        .map(owner -> owner.equals(keycloakId)).orElse(false))
                .orElseThrow(() -> new CreditNoteNotFoundException("Credit note " + creditNoteUuid + " not found"));
        return invoicePdfService.download(creditNote);
    }
}
