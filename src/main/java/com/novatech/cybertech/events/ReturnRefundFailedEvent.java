package com.novatech.cybertech.events;

import com.novatech.cybertech.dto.data.ReturnEventDto;

/**
 * Stripe accepted the refund of the return, then reported it failed ({@code refund.failed}, the
 * bank refused it): the return is {@code ACCEPTED} again, to settle by an admin.
 */
public class ReturnRefundFailedEvent extends ReturnEvent {

    public ReturnRefundFailedEvent(final ReturnEventDto returnEventDto) {
        super(returnEventDto);
    }
}
