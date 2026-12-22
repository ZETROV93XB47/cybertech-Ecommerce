package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.config.InvoiceProperties;
import com.novatech.cybertech.repositories.CreditNoteRepository;
import com.novatech.cybertech.repositories.InvoiceRepository;
import com.novatech.cybertech.services.core.InvoicePdfService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Renders the PDF of the invoices and credit notes issued more than
 * {@code cybertech.invoice.pdf-retry-delay} ago that still have none (rendering or S3 failed
 * after the issuing commit). One page of each per run: a PDF that keeps failing is retried on the
 * next run, and a document that fails does not stop the others.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InvoicePdfRecoveryTasklet extends BaseTasklet {

    private final InvoiceRepository invoiceRepository;
    private final CreditNoteRepository creditNoteRepository;
    private final InvoicePdfService invoicePdfService;
    private final InvoiceProperties invoiceProperties;

    @Value("${cybertech.invoice.pdf-job.batch-size:50}")
    private int batchSize;

    @Override
    public RepeatStatus execute(final StepContribution stepContribution, final StepArguments stepArguments) {
        final LocalDateTime issuedBefore = LocalDateTime.now().minus(invoiceProperties.getPdfRetryDelay());
        final PageRequest page = PageRequest.of(0, batchSize);
        renderAll("invoice", invoiceRepository.findUuidsWithoutPdfIssuedBefore(issuedBefore, page), invoicePdfService::renderAndStore);
        renderAll("credit note", creditNoteRepository.findUuidsWithoutPdfIssuedBefore(issuedBefore, page),
                invoicePdfService::renderAndStoreCreditNote);
        stepContribution.setExitStatus(ExitStatus.COMPLETED);
        return RepeatStatus.FINISHED;
    }

    private void renderAll(final String kind, final List<UUID> uuids, final Predicate<UUID> renderAndStore) {
        int stored = 0;
        int failed = 0;
        for (final UUID uuid : uuids) {
            try {
                if (renderAndStore.test(uuid)) {
                    stored++;
                }
            } catch (Exception e) {
                failed++;
                log.error("PDF of {} {} still not stored, retried on the next run", kind, uuid, e);
            }
        }
        if (!uuids.isEmpty()) {
            log.info("InvoicePdfRecoveryTasklet: {} {} PDF(s) stored, {} failure(s)", stored, kind, failed);
        }
    }
}
