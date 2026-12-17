package com.novatech.cybertech.events;

import com.novatech.cybertech.dto.data.ReturnEventDto;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/**
 * A product return changed. Published inside the transaction that commits the change; the
 * listeners run AFTER_COMMIT (notifications, Stripe refund request). One subclass per change.
 */
@Getter
public abstract class ReturnEvent extends ApplicationEvent {

    private final ReturnEventDto returnEventDto;

    protected ReturnEvent(final ReturnEventDto returnEventDto) {
        super(returnEventDto);
        this.returnEventDto = returnEventDto;
    }
}
