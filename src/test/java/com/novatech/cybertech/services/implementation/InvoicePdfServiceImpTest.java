package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.config.InvoiceProperties;
import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.exceptions.InvoiceNotFoundException;
import com.novatech.cybertech.fixtures.builders.InvoiceEntityBuilder;
import com.novatech.cybertech.repositories.InvoiceRepository;
import com.novatech.cybertech.services.core.InvoicePdfRenderer;
import com.novatech.cybertech.services.core.S3Service;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("InvoicePdfServiceImp — render once, store in the private bucket, keep the SHA-256")
class InvoicePdfServiceImpTest {

    private static final byte[] PDF = "%PDF-1.7 test".getBytes(StandardCharsets.US_ASCII);

    @Mock private InvoiceRepository invoiceRepository;
    @Mock private InvoicePdfRenderer renderer;
    @Mock private S3Service s3Service;

    private final InvoiceProperties properties = new InvoiceProperties();
    private InvoicePdfServiceImp service;

    @BeforeEach
    void setUp() {
        service = new InvoicePdfServiceImp(invoiceRepository, renderer, s3Service, properties);
    }

    @Test
    @DisplayName("stores invoices/<year>/<number>.pdf and records key, hash and date")
    void storesThePdf() {
        final InvoiceEntity invoice = InvoiceEntityBuilder.aValidInvoice();
        when(invoiceRepository.findByUuid(invoice.getUuid())).thenReturn(Optional.of(invoice));
        when(renderer.render(invoice)).thenReturn(PDF);

        assertThat(service.renderAndStore(invoice.getUuid())).isTrue();

        verify(s3Service).putObject("cybertech-invoices", "invoices/2026/FA-2026-000042.pdf", PDF, "application/pdf");
        verify(invoiceRepository).save(invoice);
        assertThat(invoice.getPdfKey()).isEqualTo("invoices/2026/FA-2026-000042.pdf");
        assertThat(invoice.getPdfSha256()).isEqualTo(InvoicePdfServiceImp.sha256(PDF)).hasSize(64);
        assertThat(invoice.getPdfGeneratedAt()).isNotNull();
    }

    @Test
    @DisplayName("SHA-256 of a known input")
    void sha256() {
        assertThat(InvoicePdfServiceImp.sha256("abc".getBytes(StandardCharsets.US_ASCII)))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    @DisplayName("PDF already stored: nothing rendered again")
    void alreadyStored() {
        final InvoiceEntity invoice = InvoiceEntityBuilder.aValidInvoiceBuilder().pdfKey("invoices/2026/x.pdf").build();
        when(invoiceRepository.findByUuid(invoice.getUuid())).thenReturn(Optional.of(invoice));

        assertThat(service.renderAndStore(invoice.getUuid())).isFalse();

        verifyNoInteractions(renderer, s3Service);
    }

    @Test
    @DisplayName("storage failure: the exception surfaces and the invoice keeps no PDF")
    void storageFailure() {
        final InvoiceEntity invoice = InvoiceEntityBuilder.aValidInvoice();
        when(invoiceRepository.findByUuid(invoice.getUuid())).thenReturn(Optional.of(invoice));
        when(renderer.render(invoice)).thenReturn(PDF);
        doThrow(new IllegalStateException("S3 down")).when(s3Service).putObject(any(), any(), any(), any());

        assertThatThrownBy(() -> service.renderAndStore(invoice.getUuid())).hasMessage("S3 down");

        assertThat(invoice.getPdfKey()).isNull();
        verify(invoiceRepository, never()).save(any());
    }

    @Test
    @DisplayName("unknown invoice: InvoiceNotFoundException")
    void unknown() {
        final UUID unknown = UUID.randomUUID();
        when(invoiceRepository.findByUuid(unknown)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.renderAndStore(unknown)).isInstanceOf(InvoiceNotFoundException.class);
    }
}
