package com.novatech.cybertech.events;

import com.novatech.cybertech.dto.data.ReturnEventDto;

/** The returned parcel reached the warehouse (simulated transit). */
public class ReturnReceivedEvent extends ReturnEvent {

    public ReturnReceivedEvent(final ReturnEventDto returnEventDto) {
        super(returnEventDto);
    }
}
