package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.config.InvoiceProperties;
import com.novatech.cybertech.dto.data.InvoicePdf;
import com.novatech.cybertech.entities.BillingDocumentEntity;
import com.novatech.cybertech.entities.CreditNoteEntity;
import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.exceptions.CreditNoteNotFoundException;
import com.novatech.cybertech.exceptions.InvoiceNotFoundException;
import com.novatech.cybertech.exceptions.InvoicePdfNotReadyException;
import com.novatech.cybertech.repositories.CreditNoteRepository;
import com.novatech.cybertech.repositories.InvoiceRepository;
import com.novatech.cybertech.services.core.InvoicePdfRenderer;
import com.novatech.cybertech.services.core.InvoicePdfService;
import com.novatech.cybertech.services.core.S3Service;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.UUID;

/**
 * See {@link InvoicePdfService}. Rendering runs in its own transaction ({@code REQUIRES_NEW}: it is
 * called after the issuing commit and by INVOICE_PDF_JOB). Rendering and upload happen before the
 * row is updated: a failure leaves {@code pdfKey} null for the next try. Two runs on the same
 * document write the same key with the same bytes; the {@code @Version} of the row lets one win.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InvoicePdfServiceImp implements InvoicePdfService {

    private static final String PDF_CONTENT_TYPE = "application/pdf";
    private static final String PDF_EXTENSION = ".pdf";
    private static final String KEY_FORMAT = "%s/%d/%s" + PDF_EXTENSION;
    private static final String DIGEST_ALGORITHM = "SHA-256";

    private final InvoiceRepository invoiceRepository;
    private final CreditNoteRepository creditNoteRepository;
    private final InvoicePdfRenderer invoicePdfRenderer;
    private final S3Service s3Service;
    private final InvoiceProperties invoiceProperties;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean renderAndStore(final UUID invoiceUuid) {
        final InvoiceEntity invoice = invoiceRepository.findByUuid(invoiceUuid)
                .orElseThrow(() -> new InvoiceNotFoundException("Invoice " + invoiceUuid + " not found"));
        if (!renderAndStore(invoice)) {
            return false;
        }
        invoiceRepository.save(invoice);
        return true;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean renderAndStoreCreditNote(final UUID creditNoteUuid) {
        final CreditNoteEntity creditNote = creditNoteRepository.findByUuid(creditNoteUuid)
                .orElseThrow(() -> new CreditNoteNotFoundException("Credit note " + creditNoteUuid + " not found"));
        if (!renderAndStore(creditNote)) {
            return false;
        }
        creditNoteRepository.save(creditNote);
        return true;
    }

    @Override
    public InvoicePdf download(final BillingDocumentEntity document) {
        if (document.getPdfKey() == null) {
            throw new InvoicePdfNotReadyException("The PDF of " + document.getNumber() + " is not ready yet");
        }
        return new InvoicePdf(document.getNumber() + PDF_EXTENSION,
                s3Service.getObject(invoiceProperties.getBucket(), document.getPdfKey()));
    }

    /** Renders, stores and records the PDF on {@code document}; false (nothing done) if it has one. */
    private boolean renderAndStore(final BillingDocumentEntity document) {
        if (document.getPdfKey() != null) {
            return false;
        }
        final byte[] pdf = invoicePdfRenderer.render(document);
        final String key = KEY_FORMAT.formatted(invoiceProperties.getKeyPrefix(), document.getIssuedAt().getYear(), document.getNumber());
        s3Service.putObject(invoiceProperties.getBucket(), key, pdf, PDF_CONTENT_TYPE);
        document.setPdfKey(key);
        document.setPdfSha256(sha256(pdf));
        document.setPdfGeneratedAt(LocalDateTime.now());
        log.info("PDF of {} stored ({} bytes)", document.getNumber(), pdf.length);
        return true;
    }

    static String sha256(final byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance(DIGEST_ALGORITHM).digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(DIGEST_ALGORITHM + " unavailable", e);
        }
    }
}
