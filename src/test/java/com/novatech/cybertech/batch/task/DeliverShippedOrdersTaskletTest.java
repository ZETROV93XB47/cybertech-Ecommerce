package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.repositories.OrderRepository;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeliverShippedOrdersTaskletTest {

    @Mock private OrderRepository orderRepository;
    @Mock private DeliverOrderTransactionalDelegate deliverOrderDelegate;

    @InjectMocks
    private DeliverShippedOrdersTasklet tasklet;

    private StepContribution stepContribution;
    private BaseTasklet.StepArguments stepArguments;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(tasklet, "deliveryDelay", Duration.ofHours(1));
        final JobExecution jobExecution = new JobExecution(1L, new JobInstance(1L, "JOB"), new JobParameters());
        final StepExecution stepExecution = new StepExecution("step", jobExecution);
        stepContribution = new StepContribution(stepExecution);
        stepArguments = new BaseTasklet.StepArguments("JOB", LocalDateTime.now(), new JobParameters(), stepExecution);
    }

    @Test
    void deliversEveryOrderShippedMoreThanTheDelayAgo_andIsolatesFailures() {
        when(orderRepository.findShippedIdsBefore(any(LocalDateTime.class))).thenReturn(List.of(1L, 2L, 3L, 4L));
        when(deliverOrderDelegate.deliver(eq(1L), any())).thenReturn(true);
        when(deliverOrderDelegate.deliver(eq(2L), any())).thenThrow(new OptimisticLockingFailureException("race"));
        when(deliverOrderDelegate.deliver(eq(3L), any())).thenThrow(new IllegalStateException("boom"));
        when(deliverOrderDelegate.deliver(eq(4L), any())).thenReturn(false);

        final LocalDateTime before = LocalDateTime.now().minusHours(1);
        assertThat(tasklet.execute(stepContribution, stepArguments)).isEqualTo(RepeatStatus.FINISHED);
        final LocalDateTime after = LocalDateTime.now().minusHours(1);

        final ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(orderRepository).findShippedIdsBefore(cutoff.capture());
        assertThat(cutoff.getValue()).isBetween(before, after);
        verify(deliverOrderDelegate).deliver(4L, cutoff.getValue());
        assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    }

    @Test
    void nothingToDeliver() {
        when(orderRepository.findShippedIdsBefore(any(LocalDateTime.class))).thenReturn(List.of());
        assertThat(tasklet.execute(stepContribution, stepArguments)).isEqualTo(RepeatStatus.FINISHED);
        assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    }
}
