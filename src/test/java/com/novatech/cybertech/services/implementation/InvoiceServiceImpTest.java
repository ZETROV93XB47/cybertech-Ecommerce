package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.config.InvoiceProperties;
import com.novatech.cybertech.dto.data.InvoicePdf;
import com.novatech.cybertech.dto.response.invoice.InvoiceResponseDto;
import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.OrderItemEntity;
import com.novatech.cybertech.entities.enums.DocumentSeries;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.entities.valueObjects.Money;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import com.novatech.cybertech.events.InvoiceIssuedEvent;
import com.novatech.cybertech.exceptions.InvoiceNotFoundException;
import com.novatech.cybertech.exceptions.InvoicePdfNotReadyException;
import com.novatech.cybertech.fixtures.builders.InvoiceEntityBuilder;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.mappers.entity.InvoiceMapper;
import com.novatech.cybertech.repositories.InvoiceRepository;
import com.novatech.cybertech.services.core.DocumentNumberService;
import com.novatech.cybertech.services.core.S3Service;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("InvoiceServiceImp — issue at shipping, list, download")
class InvoiceServiceImpTest {

    private static final String KEYCLOAK_ID = "kc-owner";
    private static final String NUMBER = "FA-2026-000007";
    private static final Pageable PAGE = PageRequest.of(0, 20);

    @Mock private InvoiceRepository invoiceRepository;
    @Mock private DocumentNumberService documentNumberService;
    @Mock private InvoiceMapper invoiceMapper;
    @Mock private S3Service s3Service;
    @Mock private ApplicationEventPublisher eventPublisher;

    private final InvoiceProperties properties = new InvoiceProperties();
    private InvoiceServiceImp service;

    @BeforeEach
    void setUp() {
        service = new InvoiceServiceImp(invoiceRepository, documentNumberService, properties, invoiceMapper, s3Service, eventPublisher);
    }

    private static OrderEntity shippedOrder() {
        final OrderItemEntity laptop = OrderItemEntity.builder().productName("Laptop").unitPrice(new BigDecimal("120.00"))
                .quantity(1).subtotal(new BigDecimal("120.00")).vatRate(new BigDecimal("20.00")).build();
        return OrderEntityBuilder.aValidOrderBuilder()
                .id(7L)
                .userEntity(UserEntityBuilder.aValidUserBuilder().firstName("Ada").lastName("Lovelace").build())
                .orderItemEntities(new ArrayList<>(List.of(laptop)))
                .totalAmount(new Money(new BigDecimal("115.00"), CurrencyCode.EUR))
                .discountKey("WELCOME")
                .discountAmount(new BigDecimal("10.00"))
                .shippingCost(new BigDecimal("5.00"))
                .paidAt(LocalDateTime.of(2026, 12, 1, 8, 0))
                .vatBreakdown(List.of(new VatBreakdownLine(new BigDecimal("20.00"), new BigDecimal("95.83"),
                        new BigDecimal("19.17"), new BigDecimal("115.00"))))
                .build();
    }

    @Nested
    @DisplayName("issueForOrder")
    class Issue {

        @Test
        @DisplayName("numbers the invoice, copies seller / buyer / lines / discount / frozen totals, stamps the order, publishes the event")
        void issuesAFrozenInvoice() {
            final OrderEntity order = shippedOrder();
            when(invoiceRepository.findByOrder_Id(7L)).thenReturn(Optional.empty());
            when(documentNumberService.nextNumber(any(DocumentSeries.class), anyInt())).thenReturn(NUMBER);
            when(invoiceRepository.save(any(InvoiceEntity.class))).thenAnswer(call -> {
                final InvoiceEntity persisted = call.getArgument(0);
                persisted.prePersist();
                return persisted;
            });

            final InvoiceEntity invoice = service.issueForOrder(order);

            verify(documentNumberService).nextNumber(DocumentSeries.INVOICE, LocalDate.now().getYear());
            verify(invoiceRepository).save(invoice);
            assertThat(invoice.getNumber()).isEqualTo(NUMBER);
            assertThat(invoice.getOrder()).isSameAs(order);
            assertThat(invoice.getOrderUuid()).isEqualTo(order.getUuid());
            assertThat(invoice.getOrderDate()).isEqualTo(order.getOrderDate());
            assertThat(invoice.getSeller().siren()).isEqualTo("912 345 678");
            assertThat(invoice.getBuyer().name()).isEqualTo("Ada Lovelace");
            assertThat(invoice.getLines()).extracting("designation").containsExactly("Laptop", "Livraison DHL STANDARD");
            assertThat(invoice.getDiscountLabel()).isEqualTo("WELCOME");
            assertThat(invoice.getDiscountAmount()).isEqualByComparingTo("10.00");
            assertThat(invoice.getTotalExclTax()).isEqualByComparingTo("95.83");
            assertThat(invoice.getTotalVat()).isEqualByComparingTo("19.17");
            assertThat(invoice.getTotalInclTax()).isEqualByComparingTo("115.00");
            assertThat(invoice.getCurrency()).isEqualTo("EUR");
            assertThat(invoice.getVatBreakdown()).isEqualTo(order.getVatBreakdown());
            assertThat(invoice.getPaidAt()).isEqualTo(order.getPaidAt());
            assertThat(invoice.isLateIssue()).isFalse();
            assertThat(invoice.getIssuedAt()).isNotNull();
            assertThat(invoice.getPdfKey()).isNull();
            assertThat(order.getInvoiceNumber()).isEqualTo(NUMBER);
            assertThat(order.getInvoiceUuid()).isNotNull().isEqualTo(invoice.getUuid());
            final ArgumentCaptor<InvoiceIssuedEvent> event = ArgumentCaptor.forClass(InvoiceIssuedEvent.class);
            verify(eventPublisher).publishEvent(event.capture());
            assertThat(event.getValue().getInvoiceUuid()).isEqualTo(invoice.getUuid());
        }

        @Test
        @DisplayName("order already invoiced: the existing invoice, no new number, no event")
        void idempotent() {
            final InvoiceEntity existing = InvoiceEntityBuilder.aValidInvoice();
            when(invoiceRepository.findByOrder_Id(7L)).thenReturn(Optional.of(existing));

            assertThat(service.issueForOrder(shippedOrder())).isSameAs(existing);

            verifyNoInteractions(documentNumberService, eventPublisher);
            verify(invoiceRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("lists")
    class Lists {

        @Test
        @DisplayName("findMine maps the caller's page")
        void findMine() {
            final InvoiceEntity invoice = InvoiceEntityBuilder.aValidInvoice();
            final InvoiceResponseDto dto = InvoiceResponseDto.builder().number(NUMBER).build();
            when(invoiceRepository.findByOwnerKeycloakId(KEYCLOAK_ID, PAGE)).thenReturn(new PageImpl<>(List.of(invoice)));
            when(invoiceMapper.toResponseDto(invoice)).thenReturn(dto);

            assertThat(service.findMine(KEYCLOAK_ID, PAGE).getContent()).containsExactly(dto);
        }

        @Test
        @DisplayName("findAll: [from 00:00, day after to 00:00), open bounds when absent")
        void findAllBounds() {
            when(invoiceRepository.findByIssuedAtGreaterThanEqualAndIssuedAtLessThan(any(), any(), any())).thenReturn(Page.empty());

            service.findAll(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), PAGE);
            verify(invoiceRepository).findByIssuedAtGreaterThanEqualAndIssuedAtLessThan(
                    LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2027, 1, 1, 0, 0), PAGE);

            service.findAll(null, null, PAGE);
            verify(invoiceRepository).findByIssuedAtGreaterThanEqualAndIssuedAtLessThan(
                    LocalDateTime.of(1970, 1, 1, 0, 0), LocalDateTime.of(9999, 1, 1, 0, 0), PAGE);
        }
    }

    @Nested
    @DisplayName("getPdf")
    class Pdf {

        private final InvoiceEntity invoice = InvoiceEntityBuilder.aValidInvoiceBuilder().pdfKey("invoices/2026/" + NUMBER + ".pdf").build();
        private final byte[] bytes = {1, 2, 3};

        @Test
        @DisplayName("owner: the stored bytes, named after the number")
        void owner() {
            when(invoiceRepository.findByUuid(invoice.getUuid())).thenReturn(Optional.of(invoice));
            when(invoiceRepository.findOwnerKeycloakId(invoice.getUuid())).thenReturn(Optional.of(KEYCLOAK_ID));
            when(s3Service.getObject("cybertech-invoices", invoice.getPdfKey())).thenReturn(bytes);

            final InvoicePdf pdf = service.getPdf(invoice.getUuid(), KEYCLOAK_ID, false);

            assertThat(pdf.fileName()).isEqualTo(InvoiceEntityBuilder.NUMBER + ".pdf");
            assertThat(pdf.content()).isEqualTo(bytes);
        }

        @Test
        @DisplayName("admin: any invoice, ownership not looked up")
        void admin() {
            when(invoiceRepository.findByUuid(invoice.getUuid())).thenReturn(Optional.of(invoice));
            when(s3Service.getObject(any(), any())).thenReturn(bytes);

            assertThat(service.getPdf(invoice.getUuid(), "kc-admin", true).content()).isEqualTo(bytes);
            verify(invoiceRepository, never()).findOwnerKeycloakId(any());
        }

        @Test
        @DisplayName("another user's invoice, or an invoice without owner: 404, the bucket is never read")
        void otherUser() {
            when(invoiceRepository.findByUuid(invoice.getUuid())).thenReturn(Optional.of(invoice));
            when(invoiceRepository.findOwnerKeycloakId(invoice.getUuid())).thenReturn(Optional.of("kc-other"), Optional.empty());

            assertThatThrownBy(() -> service.getPdf(invoice.getUuid(), KEYCLOAK_ID, false)).isInstanceOf(InvoiceNotFoundException.class);
            assertThatThrownBy(() -> service.getPdf(invoice.getUuid(), KEYCLOAK_ID, false)).isInstanceOf(InvoiceNotFoundException.class);
            verifyNoInteractions(s3Service);
        }

        @Test
        @DisplayName("unknown invoice: 404")
        void unknown() {
            final UUID unknown = UUID.randomUUID();
            when(invoiceRepository.findByUuid(unknown)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getPdf(unknown, KEYCLOAK_ID, true)).isInstanceOf(InvoiceNotFoundException.class);
        }

        @Test
        @DisplayName("PDF not stored yet: 409")
        void notReady() {
            final InvoiceEntity pending = InvoiceEntityBuilder.aValidInvoice();
            when(invoiceRepository.findByUuid(pending.getUuid())).thenReturn(Optional.of(pending));

            assertThatThrownBy(() -> service.getPdf(pending.getUuid(), KEYCLOAK_ID, true))
                    .isInstanceOf(InvoicePdfNotReadyException.class)
                    .hasMessageContaining(InvoiceEntityBuilder.NUMBER);
            verifyNoInteractions(s3Service);
        }
    }
}
