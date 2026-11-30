package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.events.ReturnReceivedEvent;
import com.novatech.cybertech.utils.ReturnEventUtils;
import org.springframework.context.ApplicationEventPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Marks one approved return received, in its own transaction (same reason as
 * {@link DeliverOrderTransactionalDelegate}: the tasklet runs inside the step's transaction, and
 * a failure or a concurrent change must only skip this return). The order is not changed here;
 * {@code ReturnReceivedEvent} notifies the customer after commit.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReceiveReturnTransactionalDelegate {

    private final ReturnRequestRepository returnRequestRepository;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * {@code APPROVED} → {@code RECEIVED} with {@code receivedAt}.
     *
     * @param returnId       id of the return
     * @param approvedBefore end of the transit delay: a return approved later is skipped
     * @return {@code true} when the return was received by this call
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean receive(final Long returnId, final LocalDateTime approvedBefore) {
        final ReturnRequestEntity returnRequest = returnRequestRepository.findById(returnId).orElse(null);
        if (returnRequest == null || returnRequest.getStatus() != ReturnStatus.APPROVED) {
            return false;
        }
        if (returnRequest.getApprovedAt() == null || returnRequest.getApprovedAt().isAfter(approvedBefore)) {
            return false;
        }
        returnRequest.setStatus(ReturnStatus.RECEIVED);
        returnRequest.setReceivedAt(LocalDateTime.now());
        returnRequestRepository.saveAndFlush(returnRequest);
        log.info("Return {} received ({})", returnRequest.getUuid(), returnRequest.getReturnTrackingNumber());
        eventPublisher.publishEvent(new ReturnReceivedEvent(ReturnEventUtils.toEventDto(returnRequest)));
        return true;
    }
}
