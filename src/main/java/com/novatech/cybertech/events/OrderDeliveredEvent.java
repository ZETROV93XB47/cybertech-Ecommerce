package com.novatech.cybertech.events;

import com.novatech.cybertech.dto.data.OrderEventDto;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/**
 * Published in the transaction that commits the transition to DELIVERED (and the loyalty points
 * credit that goes with it).
 */
@Getter
public class OrderDeliveredEvent extends ApplicationEvent {

    private final OrderEventDto orderEventDto;
    /** Loyalty points made available by this delivery (0 when the order earned none). */
    private final int loyaltyPoints;

    public OrderDeliveredEvent(final OrderEventDto orderEventDto, final int loyaltyPoints) {
        super(orderEventDto);
        this.orderEventDto = orderEventDto;
        this.loyaltyPoints = loyaltyPoints;
    }
}
