package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.config.InvoiceProperties;
import com.novatech.cybertech.dto.data.InvoicePdf;
import com.novatech.cybertech.dto.data.ReturnRefund;
import com.novatech.cybertech.dto.data.ReturnRefundLineAmount;
import com.novatech.cybertech.dto.data.VatSummary;
import com.novatech.cybertech.dto.response.creditnote.CreditNoteResponseDto;
import com.novatech.cybertech.entities.CreditNoteEntity;
import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.OrderItemEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import com.novatech.cybertech.events.CreditNoteIssuedEvent;
import com.novatech.cybertech.exceptions.CreditNoteNotFoundException;
import com.novatech.cybertech.fixtures.builders.CreditNoteEntityBuilder;
import com.novatech.cybertech.fixtures.builders.InvoiceEntityBuilder;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.mappers.entity.CreditNoteMapper;
import com.novatech.cybertech.repositories.CreditNoteRepository;
import com.novatech.cybertech.repositories.InvoiceRepository;
import com.novatech.cybertech.services.core.InvoicePdfService;
import com.novatech.cybertech.services.core.InvoiceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("CreditNoteServiceImp — credit note at the acceptance of a return")
class CreditNoteServiceImpTest {

    private static final String KEYCLOAK_ID = "kc-owner";
    private static final Pageable PAGE = PageRequest.of(0, 20);
    private static final BigDecimal VAT_20 = new BigDecimal("20.00");

    @Mock private CreditNoteRepository creditNoteRepository;
    @Mock private InvoiceRepository invoiceRepository;
    @Mock private InvoiceService invoiceService;
    @Mock private CreditNoteMapper creditNoteMapper;
    @Mock private InvoicePdfService invoicePdfService;
    @Mock private ApplicationEventPublisher eventPublisher;

    private CreditNoteServiceImp service;
    private OrderEntity order;
    private ReturnRequestEntity returnRequest;
    private ReturnRefund refund;

    @BeforeEach
    void setUp() {
        service = new CreditNoteServiceImp(creditNoteRepository, invoiceRepository, invoiceService, new InvoiceProperties(),
                creditNoteMapper, invoicePdfService, eventPublisher);
        final OrderItemEntity laptop = OrderItemEntity.builder().productName("Laptop").unitPrice(new BigDecimal("600.00"))
                .quantity(2).subtotal(new BigDecimal("1200.00")).vatRate(VAT_20).build();
        ReflectionTestUtils.setField(laptop, "id", 11L);
        order = OrderEntityBuilder.aValidOrderBuilder().id(7L).orderItemEntities(new ArrayList<>(List.of(laptop))).build();
        returnRequest = ReturnRequestEntity.builder().id(3L).uuid(UUID.randomUUID()).order(order).build();
        final VatBreakdownLine vat = new VatBreakdownLine(VAT_20, new BigDecimal("500.00"), new BigDecimal("100.00"), new BigDecimal("600.00"));
        refund = new ReturnRefund(new BigDecimal("600.00"), new BigDecimal("600.00"), BigDecimal.ZERO, false,
                new VatSummary(new BigDecimal("500.00"), new BigDecimal("100.00"), List.of(vat)),
                List.of(new ReturnRefundLineAmount(11L, 1, new BigDecimal("600.00"))));
    }

    private void saveAssignsId(final long id) {
        when(creditNoteRepository.save(any(CreditNoteEntity.class))).thenAnswer(call -> {
            final CreditNoteEntity saved = call.getArgument(0);
            saved.prePersist();
            ReflectionTestUtils.setField(saved, "id", id);
            return saved;
        });
    }

    @Nested
    @DisplayName("issueForReturn")
    class Issue {

        @Test
        @DisplayName("numbers AV-<year>-<id>, cites the invoice, copies the refund, stamps the return, publishes the event")
        void issuesTheCreditNote() {
            final InvoiceEntity invoice = InvoiceEntityBuilder.aValidInvoice();
            when(creditNoteRepository.findByReturnRequest_Id(3L)).thenReturn(Optional.empty());
            when(invoiceRepository.findByOrder_Id(7L)).thenReturn(Optional.of(invoice));
            saveAssignsId(5L);

            final CreditNoteEntity creditNote = service.issueForReturn(order, returnRequest, refund);

            final String number = "AV-%d-000005".formatted(LocalDate.now().getYear());
            assertThat(creditNote.getNumber()).isEqualTo(number);
            assertThat(creditNote.getInvoice()).isSameAs(invoice);
            assertThat(creditNote.getInvoiceNumber()).isEqualTo(InvoiceEntityBuilder.NUMBER);
            assertThat(creditNote.getReturnRequest()).isSameAs(returnRequest);
            assertThat(creditNote.getReturnUuid()).isEqualTo(returnRequest.getUuid());
            assertThat(creditNote.getOrderUuid()).isEqualTo(order.getUuid());
            assertThat(creditNote.getBuyer()).isEqualTo(invoice.getBuyer());
            assertThat(creditNote.getSeller().vatNumber()).isEqualTo("FR74912345678");
            assertThat(creditNote.getLines()).singleElement().satisfies(line -> {
                assertThat(line.designation()).isEqualTo("Laptop");
                assertThat(line.totalInclTax()).isEqualByComparingTo("600.00");
            });
            assertThat(creditNote.getDiscountAmount()).isEqualByComparingTo("0");
            assertThat(creditNote.getTotalExclTax()).isEqualByComparingTo("500.00");
            assertThat(creditNote.getTotalVat()).isEqualByComparingTo("100.00");
            assertThat(creditNote.getTotalInclTax()).isEqualByComparingTo("600.00");
            assertThat(creditNote.getCurrency()).isEqualTo("EUR");
            assertThat(creditNote.getVatBreakdown()).isEqualTo(refund.vat().breakdown());
            assertThat(returnRequest.getCreditNoteNumber()).isEqualTo(number);
            assertThat(returnRequest.getCreditNoteUuid()).isNotNull().isEqualTo(creditNote.getUuid());
            final ArgumentCaptor<CreditNoteIssuedEvent> event = ArgumentCaptor.forClass(CreditNoteIssuedEvent.class);
            verify(eventPublisher).publishEvent(event.capture());
            assertThat(event.getValue().getCreditNoteUuid()).isEqualTo(creditNote.getUuid());
            verify(invoiceService, never()).issueLateForOrder(any());
        }

        @Test
        @DisplayName("order without invoice (shipped before invoices existed): a late invoice is issued first")
        void issuesALateInvoiceFirst() {
            final InvoiceEntity late = InvoiceEntityBuilder.aValidInvoiceBuilder().number("FA-2026-000099").lateIssue(true).build();
            when(creditNoteRepository.findByReturnRequest_Id(3L)).thenReturn(Optional.empty());
            when(invoiceRepository.findByOrder_Id(7L)).thenReturn(Optional.empty());
            when(invoiceService.issueLateForOrder(order)).thenReturn(late);
            saveAssignsId(6L);

            final CreditNoteEntity creditNote = service.issueForReturn(order, returnRequest, refund);

            assertThat(creditNote.getInvoice()).isSameAs(late);
            assertThat(creditNote.getInvoiceNumber()).isEqualTo("FA-2026-000099");
        }

        @Test
        @DisplayName("return already credited: the existing credit note, nothing issued")
        void idempotent() {
            final CreditNoteEntity existing = CreditNoteEntityBuilder.aValidCreditNote();
            when(creditNoteRepository.findByReturnRequest_Id(3L)).thenReturn(Optional.of(existing));

            assertThat(service.issueForReturn(order, returnRequest, refund)).isSameAs(existing);

            verify(creditNoteRepository, never()).save(any());
            verifyNoInteractions(invoiceRepository, invoiceService, eventPublisher);
        }
    }

    @Nested
    @DisplayName("findMine / getPdf")
    class Read {

        private final CreditNoteEntity creditNote = CreditNoteEntityBuilder.aValidCreditNote();
        private final InvoicePdf pdf = new InvoicePdf(CreditNoteEntityBuilder.NUMBER + ".pdf", new byte[]{1});

        @Test
        @DisplayName("findMine maps the caller's page")
        void findMine() {
            final CreditNoteResponseDto dto = CreditNoteResponseDto.builder().number(CreditNoteEntityBuilder.NUMBER).build();
            when(creditNoteRepository.findByOwnerKeycloakId(KEYCLOAK_ID, PAGE)).thenReturn(new PageImpl<>(List.of(creditNote)));
            when(creditNoteMapper.toResponseDto(creditNote)).thenReturn(dto);

            assertThat(service.findMine(KEYCLOAK_ID, PAGE).getContent()).containsExactly(dto);
        }

        @Test
        @DisplayName("owner and admin download the stored PDF")
        void ownerAndAdmin() {
            when(creditNoteRepository.findByUuid(creditNote.getUuid())).thenReturn(Optional.of(creditNote));
            when(creditNoteRepository.findOwnerKeycloakId(creditNote.getUuid())).thenReturn(Optional.of(KEYCLOAK_ID));
            when(invoicePdfService.download(creditNote)).thenReturn(pdf);

            assertThat(service.getPdf(creditNote.getUuid(), KEYCLOAK_ID, false)).isSameAs(pdf);
            assertThat(service.getPdf(creditNote.getUuid(), "kc-admin", true)).isSameAs(pdf);
        }

        @Test
        @DisplayName("another user's or unknown credit note: 404, the PDF is never read")
        void notFound() {
            final UUID unknown = UUID.randomUUID();
            when(creditNoteRepository.findByUuid(creditNote.getUuid())).thenReturn(Optional.of(creditNote));
            when(creditNoteRepository.findOwnerKeycloakId(creditNote.getUuid())).thenReturn(Optional.of("kc-other"));
            when(creditNoteRepository.findByUuid(unknown)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getPdf(creditNote.getUuid(), KEYCLOAK_ID, false)).isInstanceOf(CreditNoteNotFoundException.class);
            assertThatThrownBy(() -> service.getPdf(unknown, KEYCLOAK_ID, true)).isInstanceOf(CreditNoteNotFoundException.class);
            verifyNoInteractions(invoicePdfService);
        }
    }
}
