package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.data.AdminAlertDto;

/**
 * E-mails an alert to the admins ({@code cybertech.admin.alert.recipients}): a refund that will
 * not be retried on its own (see {@code docs/returns.md}, "Alertes admin").
 */
public interface AdminAlertService {

    /**
     * Sends {@code alert} to every recipient. Never throws: a recipient that cannot be reached is
     * logged at ERROR and the others still get it (the refund stays listed in
     * {@code GET /admin/returns/refund-failures} anyway). Nothing is sent when no recipient is set.
     */
    void send(AdminAlertDto alert);
}
