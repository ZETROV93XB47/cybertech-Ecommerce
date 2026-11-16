package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.repositories.OrderRepository;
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
 * Carriers are simulated, so delivery is too: a {@code SHIPPED} order becomes {@code DELIVERED}
 * {@code cybertech.shipping.delivery-delay} after it was handed to the carrier. Runs after the
 * shipping step of the orders job. The delay counts from {@code shippedAt}, so it never overlaps
 * the modification window ({@code cybertech.shipping.grace-period}, before shipping).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeliverShippedOrdersTasklet extends BaseTasklet {

    private final OrderRepository orderRepository;
    private final DeliverOrderTransactionalDelegate deliverOrderDelegate;

    @Value("${cybertech.shipping.delivery-delay:1h}")
    private Duration deliveryDelay;

    @Override
    public RepeatStatus execute(final StepContribution stepContribution, final StepArguments stepArguments) {
        final LocalDateTime shippedBefore = LocalDateTime.now().minus(deliveryDelay);
        final List<Long> orderIds = orderRepository.findShippedIdsBefore(shippedBefore);
        int delivered = 0;
        for (final Long orderId : orderIds) {
            try {
                if (deliverOrderDelegate.deliver(orderId, shippedBefore)) {
                    delivered++;
                }
            } catch (OptimisticLockingFailureException e) {
                log.debug("Order {} changed concurrently, delivery retried on the next run", orderId);
            } catch (Exception e) {
                log.error("Error delivering order {}, moving on to the next order", orderId, e);
            }
        }
        stepContribution.setExitStatus(ExitStatus.COMPLETED);
        log.info("DeliverShippedOrdersTasklet finished: {} of {} shipped order(s) delivered", delivered, orderIds.size());
        return RepeatStatus.FINISHED;
    }
}
