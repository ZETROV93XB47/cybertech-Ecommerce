package com.novatech.cybertech.events;

import com.novatech.cybertech.dto.data.ReturnEventDto;

/** The inspection accepted the return and its settlement committed: the Stripe refund is requested after commit (ReturnRefundListener). */
public class ReturnAcceptedEvent extends ReturnEvent {

    public ReturnAcceptedEvent(final ReturnEventDto returnEventDto) {
        super(returnEventDto);
    }
}
