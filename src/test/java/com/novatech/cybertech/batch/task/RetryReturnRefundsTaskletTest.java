package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.services.core.ReturnRefundService;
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
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static java.time.temporal.ChronoUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RetryReturnRefundsTaskletTest {

    private static final int MAX_ATTEMPTS = 5;

    @Mock private ReturnRequestRepository returnRequestRepository;
    @Mock private ReturnRefundService returnRefundService;

    @InjectMocks
    private RetryReturnRefundsTasklet tasklet;

    private StepContribution stepContribution;
    private BaseTasklet.StepArguments stepArguments;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(tasklet, "retryDelay", Duration.ofMinutes(5));
        ReflectionTestUtils.setField(tasklet, "maxAttempts", MAX_ATTEMPTS);
        ReflectionTestUtils.setField(tasklet, "confirmationDelay", Duration.ofHours(1));
        final JobExecution jobExecution = new JobExecution(1L, new JobInstance(1L, "JOB"), new JobParameters());
        final StepExecution stepExecution = new StepExecution("step", jobExecution);
        stepContribution = new StepContribution(stepExecution);
        stepArguments = new BaseTasklet.StepArguments("JOB", LocalDateTime.now(), new JobParameters(), stepExecution);
    }

    @Test
    void requestsAgainTheRefundsNotAcceptedYet_belowTheAttemptLimit() {
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();
        when(returnRequestRepository.findUnrequestedRefundUuids(any(LocalDateTime.class), eq(MAX_ATTEMPTS))).thenReturn(List.of(first, second));
        when(returnRequestRepository.findOrderUuidsOfUnconfirmedRefunds(any(LocalDateTime.class))).thenReturn(List.of());
        when(returnRefundService.requestRefund(first)).thenReturn(false);
        when(returnRefundService.requestRefund(second)).thenReturn(true);

        assertThat(tasklet.execute(stepContribution, stepArguments)).isEqualTo(RepeatStatus.FINISHED);

        verify(returnRefundService).requestRefund(first);
        verify(returnRefundService).requestRefund(second);
        final ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(returnRequestRepository).findUnrequestedRefundUuids(cutoff.capture(), eq(MAX_ATTEMPTS));
        assertThat(cutoff.getValue()).isCloseTo(LocalDateTime.now().minusMinutes(5), within(5, SECONDS));
        assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    }

    @Test
    void confirmsTheSucceededRefundsWhoseWebhookNeverCame() {
        final UUID order = UUID.randomUUID();
        when(returnRequestRepository.findUnrequestedRefundUuids(any(LocalDateTime.class), eq(MAX_ATTEMPTS))).thenReturn(List.of());
        when(returnRequestRepository.findOrderUuidsOfUnconfirmedRefunds(any(LocalDateTime.class))).thenReturn(List.of(order));
        when(returnRefundService.confirmSucceededRefunds(order)).thenReturn(1);

        tasklet.execute(stepContribution, stepArguments);

        verify(returnRefundService).confirmSucceededRefunds(order);
        final ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(returnRequestRepository).findOrderUuidsOfUnconfirmedRefunds(cutoff.capture());
        assertThat(cutoff.getValue()).isCloseTo(LocalDateTime.now().minusHours(1), within(5, SECONDS));
    }

    @Test
    void nothingToDo_callsNoService() {
        when(returnRequestRepository.findUnrequestedRefundUuids(any(LocalDateTime.class), eq(MAX_ATTEMPTS))).thenReturn(List.of());
        when(returnRequestRepository.findOrderUuidsOfUnconfirmedRefunds(any(LocalDateTime.class))).thenReturn(List.of());

        assertThat(tasklet.execute(stepContribution, stepArguments)).isEqualTo(RepeatStatus.FINISHED);
        verifyNoInteractions(returnRefundService);
    }
}
