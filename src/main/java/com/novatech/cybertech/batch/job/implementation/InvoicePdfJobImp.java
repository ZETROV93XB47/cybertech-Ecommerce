package com.novatech.cybertech.batch.job.implementation;

import com.novatech.cybertech.batch.job.core.InvoicePdfJob;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.InvalidJobParametersException;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.launch.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.launch.JobRestartException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

import static com.novatech.cybertech.constants.CyberTechAppConstants.INVOICE_PDF_JOB;

/**
 * See {@link InvoicePdfJob}. On everywhere: an invoice without PDF cannot be downloaded.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InvoicePdfJobImp implements InvoicePdfJob {

    @Value("${cybertech.invoice.pdf-job.activated:true}")
    private boolean activated;

    @Qualifier(INVOICE_PDF_JOB)
    private final Job job;

    private final JobLauncher jobLauncher;

    // Two pods would render the same PDFs (harmless: same key, same bytes) — avoided anyway.
    @Override
    @Scheduled(cron = "${cybertech.invoice.pdf-job.cron:0 */5 * * * *}", zone = "UTC")
    @SchedulerLock(name = "invoicePdfJob", lockAtMostFor = "PT5M", lockAtLeastFor = "PT1M")
    public void startJob() {
        if (!activated) {
            return;
        }
        try {
            final LocalDateTime now = LocalDateTime.now();
            jobLauncher.run(job, new JobParametersBuilder().addLocalDateTime("date", now).toJobParameters());
        } catch (JobInstanceAlreadyCompleteException | JobExecutionAlreadyRunningException | JobRestartException |
                 InvalidJobParametersException e) {
            log.error("Error launching invoice PDF job", e);
        }
    }
}
