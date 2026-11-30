package com.novatech.cybertech.events;

import com.novatech.cybertech.dto.data.ReturnEventDto;

/** The inspection refused the return (refusal reason in the DTO): no refund. */
public class ReturnRefusedEvent extends ReturnEvent {

    public ReturnRefusedEvent(final ReturnEventDto returnEventDto) {
        super(returnEventDto);
    }
}
