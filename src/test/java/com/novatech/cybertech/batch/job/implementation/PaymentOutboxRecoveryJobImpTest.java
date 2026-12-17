package com.novatech.cybertech.batch.job.implementation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.InvalidJobParametersException;
import org.springframework.batch.core.job.parameters.JobParameter;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.launch.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.launch.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.launch.JobRestartException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Unit tests for {@link PaymentOutboxRecoveryJobImp} (same shape as {@code StockAlertJobImpTest}). */
@ExtendWith(MockitoExtension.class)
class PaymentOutboxRecoveryJobImpTest {

    @Mock private Job job;
    @Mock private JobLauncher jobLauncher;

    @InjectMocks
    private PaymentOutboxRecoveryJobImp scheduler;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(scheduler, "activated", true);
    }

    @Test
    void enabled_launchesTheJobWithADateParameter() throws Exception {
        scheduler.startJob();

        final ArgumentCaptor<JobParameters> captor = ArgumentCaptor.forClass(JobParameters.class);
        verify(jobLauncher).run(eq(job), captor.capture());
        final JobParameter<?> single = captor.getValue().parameters().iterator().next();
        assertThat(captor.getValue().parameters()).hasSize(1);
        assertThat(single.name()).isEqualTo("date");
        assertThat(single.value()).isInstanceOf(LocalDateTime.class);
    }

    @Test
    void disabled_neverLaunches() {
        ReflectionTestUtils.setField(scheduler, "activated", false);

        scheduler.startJob();

        verifyNoInteractions(jobLauncher);
    }

    @Test
    void launcherExceptionsAreSwallowed() throws Exception {
        when(jobLauncher.run(eq(job), any(JobParameters.class)))
                .thenThrow(new JobInstanceAlreadyCompleteException("dup"))
                .thenThrow(new JobExecutionAlreadyRunningException("running"))
                .thenThrow(new JobRestartException("restart"))
                .thenThrow(new InvalidJobParametersException("bad"));

        for (int i = 0; i < 4; i++) {
            assertThatNoException().isThrownBy(scheduler::startJob);
        }
    }
}
