package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.config.InvoiceProperties;
import com.novatech.cybertech.dto.data.InvoicePdf;
import com.novatech.cybertech.dto.response.invoice.InvoiceResponseDto;
import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import com.novatech.cybertech.events.InvoiceIssuedEvent;
import com.novatech.cybertech.exceptions.InvoiceNotFoundException;
import com.novatech.cybertech.mappers.entity.InvoiceMapper;
import com.novatech.cybertech.repositories.InvoiceRepository;
import com.novatech.cybertech.services.core.InvoiceService;
import com.novatech.cybertech.services.core.InvoicePdfService;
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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * See {@link InvoiceService}. Nothing here recomputes a price: the totals and the VAT per rate are
 * the order's frozen ones ({@link InvoiceSnapshotUtils}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InvoiceServiceImp implements InvoiceService {

    private static final LocalDateTime EARLIEST = LocalDateTime.of(1970, 1, 1, 0, 0);
    private static final LocalDateTime LATEST = LocalDateTime.of(9999, 1, 1, 0, 0);

    private final InvoiceRepository invoiceRepository;
    private final InvoiceProperties invoiceProperties;
    private final InvoiceMapper invoiceMapper;
    private final InvoicePdfService invoicePdfService;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public InvoiceEntity issueForOrder(final OrderEntity order) {
        return issue(order, false);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public InvoiceEntity issueLateForOrder(final OrderEntity order) {
        return issue(order, true);
    }

    private InvoiceEntity issue(final OrderEntity order, final boolean lateIssue) {
        final Optional<InvoiceEntity> existing = invoiceRepository.findByOrder_Id(order.getId());
        if (existing.isPresent()) {
            log.info("Order {} already has invoice {}", order.getUuid(), existing.get().getNumber());
            return existing.get();
        }
        final LocalDateTime issuedAt = LocalDateTime.now();
        final List<VatBreakdownLine> vatBreakdown = InvoiceSnapshotUtils.vatBreakdownOf(order);
        final InvoiceEntity draft = InvoiceEntity.builder()
                .number(DocumentNumberUtils.provisionalNumber())
                .issuedAt(issuedAt)
                .order(order)
                .orderUuid(order.getUuid())
                .orderDate(order.getOrderDate())
                .seller(InvoiceSnapshotUtils.sellerOf(invoiceProperties.getSeller()))
                .buyer(InvoiceSnapshotUtils.buyerOf(order))
                .lines(InvoiceSnapshotUtils.linesOf(order))
                .discountLabel(InvoiceSnapshotUtils.discountLabelOf(order))
                .discountAmount(InvoiceSnapshotUtils.discountAmountOf(order))
                .totalExclTax(InvoiceSnapshotUtils.sumOf(vatBreakdown, VatBreakdownLine::taxableAmount))
                .totalVat(InvoiceSnapshotUtils.sumOf(vatBreakdown, VatBreakdownLine::vatAmount))
                .totalInclTax(order.getTotalAmount().getAmount())
                .currency(order.getTotalAmount().getCurrencyCode().name())
                .vatBreakdown(vatBreakdown)
                .paidByStoreCredit(InvoiceSnapshotUtils.paidByStoreCreditOf(order))
                .paidAt(order.getPaidAt())
                .lateIssue(lateIssue)
                .build();
        // IDENTITY id: the insert happens here, then the number (built from the id) is updated.
        final InvoiceEntity invoice = invoiceRepository.save(draft);
        invoice.setNumber(DocumentNumberUtils.numberOf(invoice));
        order.setInvoiceUuid(invoice.getUuid());
        order.setInvoiceNumber(invoice.getNumber());
        eventPublisher.publishEvent(new InvoiceIssuedEvent(invoice.getUuid()));
        log.info("Invoice {} issued for order {}: {} {} incl. VAT ({} VAT)", invoice.getNumber(), order.getUuid(),
                invoice.getTotalInclTax(), invoice.getCurrency(), invoice.getTotalVat());
        return invoice;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<InvoiceResponseDto> findMine(final String keycloakId, final Pageable pageable) {
        return invoiceRepository.findByOwnerKeycloakId(keycloakId, pageable).map(invoiceMapper::toResponseDto);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<InvoiceResponseDto> findAll(final LocalDate from, final LocalDate to, final Pageable pageable) {
        final LocalDateTime start = from == null ? EARLIEST : from.atStartOfDay();
        final LocalDateTime end = to == null ? LATEST : to.plusDays(1).atTime(LocalTime.MIDNIGHT);
        return invoiceRepository.findByIssuedAtGreaterThanEqualAndIssuedAtLessThan(start, end, pageable)
                .map(invoiceMapper::toResponseDto);
    }

    @Override
    @Transactional(readOnly = true)
    public InvoicePdf getPdf(final UUID invoiceUuid, final String keycloakId, final boolean admin) {
        final InvoiceEntity invoice = invoiceRepository.findByUuid(invoiceUuid)
                .filter(found -> admin || invoiceRepository.findOwnerKeycloakId(invoiceUuid)
                        .map(owner -> owner.equals(keycloakId)).orElse(false))
                .orElseThrow(() -> new InvoiceNotFoundException("Invoice " + invoiceUuid + " not found"));
        return invoicePdfService.download(invoice);
    }
}
