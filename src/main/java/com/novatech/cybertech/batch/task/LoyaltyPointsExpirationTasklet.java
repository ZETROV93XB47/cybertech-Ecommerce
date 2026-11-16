package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.repositories.LoyaltyTransactionRepository;
import com.novatech.cybertech.services.core.LoyaltyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Expires the earned points left unspent past their lot's expiry date, lot by lot (each in its
 * own transaction through {@link LoyaltyService#expireLot}): a failure only skips that lot.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoyaltyPointsExpirationTasklet extends BaseTasklet {

    private static final long FIRST_ID = 0L;

    private final LoyaltyTransactionRepository loyaltyTransactionRepository;
    private final LoyaltyService loyaltyService;

    @Value("${cybertech.loyalty.expiration.batch-size:200}")
    private int batchSize;

    @Override
    public RepeatStatus execute(final StepContribution stepContribution, final StepArguments stepArguments) {
        final LocalDateTime now = LocalDateTime.now();
        int lots = 0;
        int points = 0;
        List<Long> page = loyaltyTransactionRepository.findExpiredLotIdsAfter(now, FIRST_ID, PageRequest.of(0, batchSize));
        while (!page.isEmpty()) {
            for (final Long lotId : page) {
                try {
                    final int expired = loyaltyService.expireLot(lotId, now);
                    if (expired > 0) {
                        lots++;
                        points += expired;
                    }
                } catch (Exception e) {
                    log.error("Loyalty lot {} could not be expired, moving on to the next lot", lotId, e);
                }
            }
            page = loyaltyTransactionRepository.findExpiredLotIdsAfter(now, page.getLast(), PageRequest.of(0, batchSize));
        }
        stepContribution.setExitStatus(ExitStatus.COMPLETED);
        log.info("LoyaltyPointsExpirationTasklet finished: {} point(s) expired over {} lot(s)", points, lots);
        return RepeatStatus.FINISHED;
    }
}
