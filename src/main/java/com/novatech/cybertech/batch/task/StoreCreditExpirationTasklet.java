package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.repositories.StoreCreditTransactionRepository;
import com.novatech.cybertech.services.core.StoreCreditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Expires the store credit left unspent past their lot's expiry date, lot by lot (each in its
 * own transaction through {@link StoreCreditService#expireLot}): a failure only skips that lot.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StoreCreditExpirationTasklet extends BaseTasklet {

    private static final long FIRST_ID = 0L;

    private final StoreCreditTransactionRepository storeCreditTransactionRepository;
    private final StoreCreditService storeCreditService;

    @Value("${cybertech.store-credit.expiration.batch-size:200}")
    private int batchSize;

    @Override
    public RepeatStatus execute(final StepContribution stepContribution, final StepArguments stepArguments) {
        final LocalDateTime now = LocalDateTime.now();
        int lots = 0;
        BigDecimal amount = BigDecimal.ZERO;
        List<Long> page = storeCreditTransactionRepository.findExpiredLotIdsAfter(now, FIRST_ID, PageRequest.of(0, batchSize));
        while (!page.isEmpty()) {
            for (final Long lotId : page) {
                try {
                    final BigDecimal expired = storeCreditService.expireLot(lotId, now);
                    if (expired.signum() > 0) {
                        lots++;
                        amount = amount.add(expired);
                    }
                } catch (Exception e) {
                    log.error("Store credit lot {} could not be expired, moving on to the next lot", lotId, e);
                }
            }
            page = storeCreditTransactionRepository.findExpiredLotIdsAfter(now, page.getLast(), PageRequest.of(0, batchSize));
        }
        stepContribution.setExitStatus(ExitStatus.COMPLETED);
        log.info("StoreCreditExpirationTasklet finished: {} EUR expired over {} lot(s)", amount, lots);
        return RepeatStatus.FINISHED;
    }
}
