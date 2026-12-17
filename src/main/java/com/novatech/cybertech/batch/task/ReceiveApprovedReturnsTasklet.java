package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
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
 * Carriers are simulated, so the return transit is too: an {@code APPROVED} return becomes
 * {@code RECEIVED} {@code cybertech.returns.transit-delay} after its approval (the label is
 * issued then). One return failing never blocks the others.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReceiveApprovedReturnsTasklet extends BaseTasklet {

    private final ReturnRequestRepository returnRequestRepository;
    private final ReceiveReturnTransactionalDelegate receiveReturnDelegate;

    @Value("${cybertech.returns.transit-delay:1h}")
    private Duration transitDelay;

    @Override
    public RepeatStatus execute(final StepContribution stepContribution, final StepArguments stepArguments) {
        final LocalDateTime approvedBefore = LocalDateTime.now().minus(transitDelay);
        final List<Long> returnIds = returnRequestRepository.findApprovedIdsBefore(approvedBefore);
        int received = 0;
        for (final Long returnId : returnIds) {
            try {
                if (receiveReturnDelegate.receive(returnId, approvedBefore)) {
                    received++;
                }
            } catch (OptimisticLockingFailureException e) {
                log.debug("Return {} changed concurrently, reception retried on the next run", returnId);
            } catch (Exception e) {
                log.error("Error receiving return {}, moving on to the next return", returnId, e);
            }
        }
        stepContribution.setExitStatus(ExitStatus.COMPLETED);
        log.info("ReceiveApprovedReturnsTasklet finished: {} of {} approved return(s) received", received, returnIds.size());
        return RepeatStatus.FINISHED;
    }
}
