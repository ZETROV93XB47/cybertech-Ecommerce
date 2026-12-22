package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.repositories.StoreCreditTransactionRepository;
import com.novatech.cybertech.services.core.StoreCreditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StoreCreditExpirationTaskletTest {

    private static final int BATCH_SIZE = 2;

    @Mock private StoreCreditTransactionRepository storeCreditTransactionRepository;
    @Mock private StoreCreditService storeCreditService;

    @InjectMocks
    private StoreCreditExpirationTasklet tasklet;

    private StepContribution stepContribution;
    private BaseTasklet.StepArguments stepArguments;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(tasklet, "batchSize", BATCH_SIZE);
        final JobExecution jobExecution = new JobExecution(1L, new JobInstance(1L, "JOB"), new JobParameters());
        final StepExecution stepExecution = new StepExecution("step", jobExecution);
        stepContribution = new StepContribution(stepExecution);
        stepArguments = new BaseTasklet.StepArguments("JOB", LocalDateTime.now(), new JobParameters(), stepExecution);
    }

    @Test
    void pagesByLastIdAndIsolatesFailures() {
        final PageRequest page = PageRequest.of(0, BATCH_SIZE);
        when(storeCreditTransactionRepository.findExpiredLotIdsAfter(any(LocalDateTime.class), eq(0L), eq(page))).thenReturn(List.of(3L, 4L));
        when(storeCreditTransactionRepository.findExpiredLotIdsAfter(any(LocalDateTime.class), eq(4L), eq(page))).thenReturn(List.of(9L));
        when(storeCreditTransactionRepository.findExpiredLotIdsAfter(any(LocalDateTime.class), eq(9L), eq(page))).thenReturn(List.of());
        when(storeCreditService.expireLot(eq(3L), any())).thenReturn(new BigDecimal("519.00"));
        when(storeCreditService.expireLot(eq(4L), any())).thenThrow(new IllegalStateException("boom"));
        when(storeCreditService.expireLot(eq(9L), any())).thenReturn(BigDecimal.ZERO);

        assertThat(tasklet.execute(stepContribution, stepArguments)).isEqualTo(RepeatStatus.FINISHED);

        verify(storeCreditService).expireLot(eq(9L), any());
        assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    }
}
