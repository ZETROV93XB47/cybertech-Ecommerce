package com.novatech.cybertech.listener;

import com.novatech.cybertech.events.AdminAlertEvent;
import com.novatech.cybertech.services.core.AdminAlertService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import static com.novatech.cybertech.constants.CyberTechAppConstants.APPLICATION_ASYNC_TASK_EXECUTOR;

/**
 * Sends the admin alert e-mail once what it reports is committed: an admin must not be told to
 * settle a refund that a rollback took back.
 */
@Component
@RequiredArgsConstructor
public class AdminAlertListener {

    private final AdminAlertService adminAlertService;

    @Async(APPLICATION_ASYNC_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(final AdminAlertEvent event) {
        adminAlertService.send(event.getAdminAlertDto());
    }
}
