package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static java.time.temporal.ChronoUnit.SECONDS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReceiveApprovedReturnsTaskletTest {

    @Mock private ReturnRequestRepository returnRequestRepository;
    @Mock private ReceiveReturnTransactionalDelegate receiveReturnDelegate;

    @InjectMocks
    private ReceiveApprovedReturnsTasklet tasklet;

    private StepContribution stepContribution;
    private BaseTasklet.StepArguments stepArguments;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(tasklet, "transitDelay", Duration.ofHours(1));
        final JobExecution jobExecution = new JobExecution(1L, new JobInstance(1L, "JOB"), new JobParameters());
        final StepExecution stepExecution = new StepExecution("step", jobExecution);
        stepContribution = new StepContribution(stepExecution);
        stepArguments = new BaseTasklet.StepArguments("JOB", LocalDateTime.now(), new JobParameters(), stepExecution);
    }

    @Test
    void receivesEveryReturnApprovedMoreThanTheDelayAgo_andIsolatesFailures() {
        when(returnRequestRepository.findApprovedIdsBefore(any(LocalDateTime.class))).thenReturn(List.of(1L, 2L, 3L, 4L));
        when(receiveReturnDelegate.receive(eq(1L), any())).thenReturn(true);
        when(receiveReturnDelegate.receive(eq(2L), any())).thenThrow(new OptimisticLockingFailureException("race"));
        when(receiveReturnDelegate.receive(eq(3L), any())).thenThrow(new IllegalStateException("boom"));
        when(receiveReturnDelegate.receive(eq(4L), any())).thenReturn(false);

        final RepeatStatus status = tasklet.execute(stepContribution, stepArguments);

        assertThat(status).isEqualTo(RepeatStatus.FINISHED);
        assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
        // Every id was tried: neither the conflict nor the failure stopped the loop.
        verify(receiveReturnDelegate).receive(eq(4L), any());
    }

    @Test
    void cutoffIsNowMinusTheTransitDelay_andTheSameCutoffGoesToTheDelegate() {
        when(returnRequestRepository.findApprovedIdsBefore(any(LocalDateTime.class))).thenReturn(List.of(7L));
        when(receiveReturnDelegate.receive(eq(7L), any())).thenReturn(true);

        tasklet.execute(stepContribution, stepArguments);

        final ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(returnRequestRepository).findApprovedIdsBefore(cutoff.capture());
        assertThat(cutoff.getValue()).isCloseTo(LocalDateTime.now().minusHours(1), within(5, SECONDS));
        verify(receiveReturnDelegate).receive(7L, cutoff.getValue());
    }

    @Test
    void nothingApproved_completesWithoutCallingTheDelegate() {
        when(returnRequestRepository.findApprovedIdsBefore(any(LocalDateTime.class))).thenReturn(List.of());

        assertThat(tasklet.execute(stepContribution, stepArguments)).isEqualTo(RepeatStatus.FINISHED);

        verifyNoInteractions(receiveReturnDelegate);
    }
}
