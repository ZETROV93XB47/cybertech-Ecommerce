package com.novatech.cybertech.events;

import com.novatech.cybertech.dto.data.ReturnEventDto;

/** Stripe confirmed the refund of the return (amount in the DTO). */
public class ReturnRefundedEvent extends ReturnEvent {

    public ReturnRefundedEvent(final ReturnEventDto returnEventDto) {
        super(returnEventDto);
    }
}
