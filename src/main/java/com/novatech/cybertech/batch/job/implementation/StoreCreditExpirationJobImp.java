package com.novatech.cybertech.batch.job.implementation;

import com.novatech.cybertech.batch.job.core.StoreCreditExpirationJob;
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

import static com.novatech.cybertech.constants.CyberTechAppConstants.STORE_CREDIT_EXPIRATION_JOB;

/**
 * See {@link StoreCreditExpirationJob}. Daily: the expiry dates are a year away, an hour of
 * delay does not matter.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StoreCreditExpirationJobImp implements StoreCreditExpirationJob {

    @Value("${cybertech.store-credit.expiration.job.activated:true}")
    private boolean activated;

    @Qualifier(STORE_CREDIT_EXPIRATION_JOB)
    private final Job job;

    private final JobLauncher jobLauncher;

    // Two pods must not both expire the same lots (see RedisConfig#lockProvider); the re-check
    // in StoreCreditServiceImp#expireLot plus @Version on the lot are the second guard.
    @Override
    @Scheduled(cron = "${cybertech.store-credit.expiration.job.cron:0 45 3 * * *}", zone = "Europe/Paris")
    @SchedulerLock(name = "storeCreditExpirationJob", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void startJob() {
        if (!activated) {
            return;
        }
        try {
            jobLauncher.run(job, new JobParametersBuilder().addLocalDateTime("date", LocalDateTime.now()).toJobParameters());
        } catch (JobInstanceAlreadyCompleteException | JobExecutionAlreadyRunningException | JobRestartException |
                 InvalidJobParametersException e) {
            log.error("Error launching store credit expiration job", e);
        }
    }
}
