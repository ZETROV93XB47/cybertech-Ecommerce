package com.novatech.cybertech.batch.job.implementation;

import com.novatech.cybertech.batch.job.core.PaymentOutboxRecoveryJob;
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

import static com.novatech.cybertech.constants.CyberTechAppConstants.PAYMENT_OUTBOX_RECOVERY_JOB;

/**
 * See {@link PaymentOutboxRecoveryJob} for the contract's intent. On by default and every minute:
 * a customer charged for an order still shown unpaid is the case to shorten.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentOutboxRecoveryJobImp implements PaymentOutboxRecoveryJob {

    @Value("${cybertech.payment.outbox.job.activated:true}")
    private boolean activated;

    @Qualifier(PAYMENT_OUTBOX_RECOVERY_JOB)
    private final Job job;

    private final JobLauncher jobLauncher;

    // One pod at a time (see RedisConfig#lockProvider). The outbox row lock of
    // PaymentOutboxTransactionalDelegateImp#applyWithinTransaction is the second guard, against
    // the AFTER_COMMIT listener as well.
    @Override
    @Scheduled(cron = "${cybertech.payment.outbox.job.cron:30 * * * * *}", zone = "UTC")
    @SchedulerLock(name = "paymentOutboxRecoveryJob", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    public void startJob() {
        if (!activated) {
            return;
        }
        try {
            final LocalDateTime now = LocalDateTime.now();
            jobLauncher.run(job, new JobParametersBuilder().addLocalDateTime("date", now).toJobParameters());
        } catch (JobInstanceAlreadyCompleteException | JobExecutionAlreadyRunningException | JobRestartException |
                 InvalidJobParametersException e) {
            log.error("Error launching " + PAYMENT_OUTBOX_RECOVERY_JOB, e);
        }
    }
}
