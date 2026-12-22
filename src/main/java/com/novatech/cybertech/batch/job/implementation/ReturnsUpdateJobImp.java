package com.novatech.cybertech.batch.job.implementation;

import com.novatech.cybertech.batch.job.core.ReturnsUpdateJob;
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

import static com.novatech.cybertech.constants.CyberTechAppConstants.RETURNS_UPDATE_JOB;

/**
 * See {@link ReturnsUpdateJob} for the contract's intent. On by default, like the orders job
 * that simulates the delivery: carriers are simulated everywhere.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReturnsUpdateJobImp implements ReturnsUpdateJob {

    @Value("${cybertech.returns.job.activated:true}")
    private boolean activated;

    @Qualifier(RETURNS_UPDATE_JOB)
    private final Job job;

    private final JobLauncher jobLauncher;

    // One pod at a time (see RedisConfig#lockProvider). The APPROVED re-check of
    // ReceiveReturnTransactionalDelegate#receive is the second guard.
    @Override
    @Scheduled(cron = "${cybertech.returns.job.cron:0 */10 * * * *}", zone = "UTC")
    @SchedulerLock(name = "returnsUpdateJob", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
    public void startJob() {
        if (!activated) {
            return;
        }
        try {
            final LocalDateTime now = LocalDateTime.now();
            jobLauncher.run(job, new JobParametersBuilder().addLocalDateTime("date", now).toJobParameters());
        } catch (JobInstanceAlreadyCompleteException | JobExecutionAlreadyRunningException | JobRestartException |
                 InvalidJobParametersException e) {
            log.error("Error launching " + RETURNS_UPDATE_JOB, e);
        }
    }
}
