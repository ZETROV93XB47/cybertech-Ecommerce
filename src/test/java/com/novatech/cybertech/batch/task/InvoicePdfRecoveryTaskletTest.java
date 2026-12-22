package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.config.InvoiceProperties;
import com.novatech.cybertech.repositories.CreditNoteRepository;
import com.novatech.cybertech.repositories.InvoiceRepository;
import com.novatech.cybertech.services.core.InvoicePdfService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Unit tests for {@link InvoicePdfRecoveryTasklet}: one page, older than the retry delay, failures isolated. */
@ExtendWith(MockitoExtension.class)
class InvoicePdfRecoveryTaskletTest {

    private static final int BATCH_SIZE = 3;

    @Mock private InvoiceRepository invoiceRepository;
    @Mock private CreditNoteRepository creditNoteRepository;
    @Mock private InvoicePdfService invoicePdfService;

    private final InvoiceProperties properties = new InvoiceProperties();
    private InvoicePdfRecoveryTasklet tasklet;
    private StepContribution stepContribution;
    private BaseTasklet.StepArguments stepArguments;

    @BeforeEach
    void setUp() {
        properties.setPdfRetryDelay(Duration.ofMinutes(2));
        tasklet = new InvoicePdfRecoveryTasklet(invoiceRepository, creditNoteRepository, invoicePdfService, properties);
        ReflectionTestUtils.setField(tasklet, "batchSize", BATCH_SIZE);
        final JobExecution jobExecution = new JobExecution(1L, new JobInstance(1L, "INVOICE_PDF_JOB"), new JobParameters());
        final StepExecution stepExecution = new StepExecution("invoicePdfRecoveryStep", jobExecution);
        stepContribution = new StepContribution(stepExecution);
        stepArguments = new BaseTasklet.StepArguments("INVOICE_PDF_JOB", LocalDateTime.now(), new JobParameters(), stepExecution);
    }

    @Test
    @DisplayName("renders every invoice of the page; a failure does not stop the others")
    void rendersEachInvoiceAndIsolatesFailures() {
        final UUID first = UUID.randomUUID();
        final UUID failing = UUID.randomUUID();
        final UUID raced = UUID.randomUUID();
        when(invoiceRepository.findUuidsWithoutPdfIssuedBefore(any(), eq(PageRequest.of(0, BATCH_SIZE))))
                .thenReturn(List.of(first, failing, raced));
        when(invoicePdfService.renderAndStore(first)).thenReturn(true);
        when(invoicePdfService.renderAndStore(failing)).thenThrow(new IllegalStateException("S3 down"));
        when(invoicePdfService.renderAndStore(raced)).thenReturn(false);

        final RepeatStatus status = tasklet.execute(stepContribution, stepArguments);

        assertThat(status).isEqualTo(RepeatStatus.FINISHED);
        assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
        verify(invoicePdfService).renderAndStore(raced);
    }

    @Test
    @DisplayName("credit notes without PDF are rendered too, after the invoices; a failure does not stop them")
    void rendersCreditNotes() {
        final UUID invoice = UUID.randomUUID();
        final UUID creditNote = UUID.randomUUID();
        when(invoiceRepository.findUuidsWithoutPdfIssuedBefore(any(), any())).thenReturn(List.of(invoice));
        when(creditNoteRepository.findUuidsWithoutPdfIssuedBefore(any(), eq(PageRequest.of(0, BATCH_SIZE)))).thenReturn(List.of(creditNote));
        when(invoicePdfService.renderAndStore(invoice)).thenThrow(new IllegalStateException("S3 down"));
        when(invoicePdfService.renderAndStoreCreditNote(creditNote)).thenReturn(true);

        tasklet.execute(stepContribution, stepArguments);

        verify(invoicePdfService).renderAndStoreCreditNote(creditNote);
        assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    }

    @Test
    @DisplayName("only invoices issued before now minus the retry delay; nothing to do on an empty page")
    void retryDelayAndEmptyPage() {
        when(invoiceRepository.findUuidsWithoutPdfIssuedBefore(any(), any())).thenReturn(List.of());
        when(creditNoteRepository.findUuidsWithoutPdfIssuedBefore(any(), any())).thenReturn(List.of());
        final LocalDateTime before = LocalDateTime.now().minusMinutes(2);

        tasklet.execute(stepContribution, stepArguments);

        final ArgumentCaptor<LocalDateTime> issuedBefore = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(invoiceRepository).findUuidsWithoutPdfIssuedBefore(issuedBefore.capture(), any());
        assertThat(issuedBefore.getValue()).isBetween(before, LocalDateTime.now().minusMinutes(2));
        verifyNoInteractions(invoicePdfService);
    }
}
