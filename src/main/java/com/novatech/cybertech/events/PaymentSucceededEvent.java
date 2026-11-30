package com.novatech.cybertech.events;

import com.novatech.cybertech.dto.request.stripe.StripeWebhookEventDto;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

import java.util.UUID;

@Getter
public class PaymentSucceededEvent extends ApplicationEvent {
    private final StripeWebhookEventDto stripeEvent;

    /**
     * The {@code PaymentOutboxEntity} row recorded with the payment change: the AFTER_COMMIT
     * listener applies the outcome through it. Null when the event is built from a row being
     * applied (the row is then already known) or by a test.
     */
    private final UUID outboxUuid;

    public PaymentSucceededEvent(StripeWebhookEventDto stripeEvent) {
        this(stripeEvent, null);
    }

    public PaymentSucceededEvent(StripeWebhookEventDto stripeEvent, UUID outboxUuid) {
        super(stripeEvent);
        this.stripeEvent = stripeEvent;
        this.outboxUuid = outboxUuid;
    }
}
