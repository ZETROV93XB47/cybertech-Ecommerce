package com.novatech.cybertech.events;

import com.novatech.cybertech.dto.data.ReturnEventDto;

/** Return approved (withdrawal at request time, or by an admin): return label issued. */
public class ReturnApprovedEvent extends ReturnEvent {

    public ReturnApprovedEvent(final ReturnEventDto returnEventDto) {
        super(returnEventDto);
    }
}
