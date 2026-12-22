package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.dto.data.ReturnInspectionCandidate;
import com.novatech.cybertech.entities.enums.ReturnInspectionDecision;
import com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.services.core.ReturnSettlementTransactionalDelegate;
import com.novatech.cybertech.utils.ReturnInspectionSimulationUtils;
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
import java.util.UUID;

import static java.time.temporal.ChronoUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AutoInspectReturnsTaskletTest {

    @Mock private ReturnRequestRepository returnRequestRepository;
    @Mock private ReturnSettlementTransactionalDelegate returnSettlementDelegate;

    @InjectMocks
    private AutoInspectReturnsTasklet tasklet;

    private StepContribution stepContribution;
    private BaseTasklet.StepArguments stepArguments;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(tasklet, "enabled", true);
        ReflectionTestUtils.setField(tasklet, "inspectionDelay", Duration.ofMinutes(10));
        final JobExecution jobExecution = new JobExecution(1L, new JobInstance(1L, "JOB"), new JobParameters());
        final StepExecution stepExecution = new StepExecution("step", jobExecution);
        stepContribution = new StepContribution(stepExecution);
        stepArguments = new BaseTasklet.StepArguments("JOB", LocalDateTime.now(), new JobParameters(), stepExecution);
    }

    @Test
    void inspectsTheReturnsReceivedMoreThanTheDelayAgo_withTheSimulationRule() {
        final ReturnInspectionCandidate accepted = candidate("changed my mind");
        final ReturnInspectionCandidate refused = candidate("#refuse scratched");
        final ReturnInspectionCandidate noComment = candidate(null);
        when(returnRequestRepository.findInspectionCandidates(any(LocalDateTime.class))).thenReturn(List.of(accepted, refused, noComment));

        assertThat(tasklet.execute(stepContribution, stepArguments)).isEqualTo(RepeatStatus.FINISHED);

        verify(returnSettlementDelegate).inspect(accepted.orderUuid(), accepted.returnUuid(), ReturnInspectionDecision.ACCEPT, null);
        verify(returnSettlementDelegate).inspect(refused.orderUuid(), refused.returnUuid(), ReturnInspectionDecision.REFUSE,
                ReturnInspectionSimulationUtils.SIMULATED_REFUSAL_REASON);
        verify(returnSettlementDelegate).inspect(noComment.orderUuid(), noComment.returnUuid(), ReturnInspectionDecision.ACCEPT, null);
        final ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(returnRequestRepository).findInspectionCandidates(cutoff.capture());
        assertThat(cutoff.getValue()).isCloseTo(LocalDateTime.now().minusMinutes(10), within(5, SECONDS));
        assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    }

    @Test
    void aFailingReturn_doesNotStopTheOthers() {
        final ReturnInspectionCandidate concurrent = candidate(null);
        final ReturnInspectionCandidate inspectedByAnAdmin = candidate(null);
        final ReturnInspectionCandidate broken = candidate(null);
        final ReturnInspectionCandidate fine = candidate(null);
        when(returnRequestRepository.findInspectionCandidates(any(LocalDateTime.class)))
                .thenReturn(List.of(concurrent, inspectedByAnAdmin, broken, fine));
        when(returnSettlementDelegate.inspect(any(), any(), any(), isNull())).thenAnswer(invocation -> {
            final UUID returnUuid = invocation.getArgument(1);
            if (returnUuid.equals(concurrent.returnUuid())) {
                throw new OptimisticLockingFailureException("race");
            }
            if (returnUuid.equals(inspectedByAnAdmin.returnUuid())) {
                throw new InvalidReturnStatusTransitionException("already accepted");
            }
            if (returnUuid.equals(broken.returnUuid())) {
                throw new IllegalStateException("boom");
            }
            return null;
        });

        assertThat(tasklet.execute(stepContribution, stepArguments)).isEqualTo(RepeatStatus.FINISHED);

        verify(returnSettlementDelegate).inspect(fine.orderUuid(), fine.returnUuid(), ReturnInspectionDecision.ACCEPT, null);
        assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    }

    @Test
    void disabled_inspectsNothing() {
        ReflectionTestUtils.setField(tasklet, "enabled", false);

        assertThat(tasklet.execute(stepContribution, stepArguments)).isEqualTo(RepeatStatus.FINISHED);

        verifyNoInteractions(returnRequestRepository, returnSettlementDelegate);
        assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    }

    private static ReturnInspectionCandidate candidate(final String comment) {
        return new ReturnInspectionCandidate(UUID.randomUUID(), UUID.randomUUID(), comment);
    }
}
