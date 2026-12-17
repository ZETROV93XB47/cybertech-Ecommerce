package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.config.InvoiceProperties;
import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.exceptions.InvoiceNotFoundException;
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
 * See {@link InvoicePdfService}. Runs in its own transaction ({@code REQUIRES_NEW}: it is called
 * after the shipping commit and by INVOICE_PDF_JOB). Rendering and upload happen before the
 * invoice row is updated: a failure leaves {@code pdfKey} null for the next try. Two runs on the
 * same invoice write the same key with the same bytes; the {@code @Version} of the row lets one
 * of them win.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InvoicePdfServiceImp implements InvoicePdfService {

    private static final String PDF_CONTENT_TYPE = "application/pdf";
    private static final String KEY_FORMAT = "%s/%d/%s.pdf";
    private static final String DIGEST_ALGORITHM = "SHA-256";

    private final InvoiceRepository invoiceRepository;
    private final InvoicePdfRenderer invoicePdfRenderer;
    private final S3Service s3Service;
    private final InvoiceProperties invoiceProperties;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean renderAndStore(final UUID invoiceUuid) {
        final InvoiceEntity invoice = invoiceRepository.findByUuid(invoiceUuid)
                .orElseThrow(() -> new InvoiceNotFoundException("Invoice " + invoiceUuid + " not found"));
        if (invoice.getPdfKey() != null) {
            return false;
        }
        final byte[] pdf = invoicePdfRenderer.render(invoice);
        final String key = KEY_FORMAT.formatted(invoiceProperties.getKeyPrefix(), invoice.getIssuedAt().getYear(), invoice.getNumber());
        s3Service.putObject(invoiceProperties.getBucket(), key, pdf, PDF_CONTENT_TYPE);
        invoice.setPdfKey(key);
        invoice.setPdfSha256(sha256(pdf));
        invoice.setPdfGeneratedAt(LocalDateTime.now());
        invoiceRepository.save(invoice);
        log.info("PDF of invoice {} stored ({} bytes)", invoice.getNumber(), pdf.length);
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
