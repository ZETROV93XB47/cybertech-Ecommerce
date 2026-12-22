package com.novatech.cybertech.events;

import com.novatech.cybertech.dto.data.AdminAlertDto;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/**
 * Something an admin must handle by hand. Published inside the transaction that records it; the
 * e-mail goes out AFTER_COMMIT ({@code AdminAlertListener}).
 */
@Getter
public class AdminAlertEvent extends ApplicationEvent {

    private final AdminAlertDto adminAlertDto;

    public AdminAlertEvent(final AdminAlertDto adminAlertDto) {
        super(adminAlertDto);
        this.adminAlertDto = adminAlertDto;
    }
}
