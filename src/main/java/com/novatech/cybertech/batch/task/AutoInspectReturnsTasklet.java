package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.dto.data.ReturnInspectionCandidate;
import com.novatech.cybertech.entities.enums.ReturnInspectionDecision;
import com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.services.core.ReturnSettlementTransactionalDelegate;
import com.novatech.cybertech.utils.ReturnInspectionSimulationUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Simulated warehouse inspection (step 2 of {@code RETURNS_UPDATE_JOB}): a return {@code RECEIVED}
 * for more than {@code cybertech.returns.inspection-delay} is inspected with the deterministic rule
 * of {@link ReturnInspectionSimulationUtils} ({@code #REFUSE} in the comment refuses it, anything
 * else accepts it). On by default ({@code cybertech.returns.auto-inspection.enabled}), off in prod
 * where an admin inspects ({@code POST /admin/returns/{uuid}/inspect}). One transaction per return
 * ({@link ReturnSettlementTransactionalDelegate}, {@code REQUIRES_NEW}): a failure only skips it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AutoInspectReturnsTasklet extends BaseTasklet {

    private final ReturnRequestRepository returnRequestRepository;
    private final ReturnSettlementTransactionalDelegate returnSettlementDelegate;

    @Value("${cybertech.returns.auto-inspection.enabled:true}")
    private boolean enabled;

    @Value("${cybertech.returns.inspection-delay:10m}")
    private Duration inspectionDelay;

    @Override
    public RepeatStatus execute(final StepContribution stepContribution, final StepArguments stepArguments) {
        stepContribution.setExitStatus(ExitStatus.COMPLETED);
        if (!enabled) {
            log.debug("AutoInspectReturnsTasklet skipped: cybertech.returns.auto-inspection.enabled=false");
            return RepeatStatus.FINISHED;
        }
        final List<ReturnInspectionCandidate> candidates =
                returnRequestRepository.findInspectionCandidates(LocalDateTime.now().minus(inspectionDelay));
        int inspected = 0;
        for (final ReturnInspectionCandidate candidate : candidates) {
            final ReturnInspectionDecision decision = ReturnInspectionSimulationUtils.decisionFor(candidate.comment());
            try {
                returnSettlementDelegate.inspect(candidate.orderUuid(), candidate.returnUuid(), decision,
                        ReturnInspectionSimulationUtils.refusalReasonFor(decision));
                inspected++;
                log.info("Return {} inspected (simulation): {}", candidate.returnUuid(), decision);
            } catch (OptimisticLockingFailureException | InvalidReturnStatusTransitionException e) {
                log.debug("Return {} changed concurrently (inspected by an admin?), skipped: {}", candidate.returnUuid(), e.getMessage());
            } catch (Exception e) {
                log.error("Error inspecting return {}, moving on to the next return", candidate.returnUuid(), e);
            }
        }
        log.info("AutoInspectReturnsTasklet finished: {} of {} received return(s) inspected", inspected, candidates.size());
        return RepeatStatus.FINISHED;
    }
}
