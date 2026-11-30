package com.novatech.cybertech.utils;

import com.novatech.cybertech.dto.data.ReturnEventDto;
import com.novatech.cybertech.dto.data.ReturnNotificationPayload;
import com.novatech.cybertech.entities.ReturnRequestEntity;

/**
 * Builds the snapshot carried by the return events (inside the transaction, from the entity) and
 * the notification payload built from it (in the AFTER_COMMIT listeners). Shared by every place
 * that publishes a return event and by both notification listeners.
 */
public final class ReturnEventUtils {

    private ReturnEventUtils() {
    }

    /** Snapshot of {@code returnRequest}; reads its order and user, so call it inside the transaction. */
    public static ReturnEventDto toEventDto(final ReturnRequestEntity returnRequest) {
        return ReturnEventDto.builder()
                .returnUuid(returnRequest.getUuid())
                .orderUuid(returnRequest.getOrder() != null ? returnRequest.getOrder().getUuid() : null)
                .trackingNumber(returnRequest.getReturnTrackingNumber())
                .carrier(returnRequest.getCarrier())
                .refusalReason(returnRequest.getRefusalReason())
                .refundAmount(returnRequest.getRefundAmount())
                .userContactDto(returnRequest.getUser() != null ? UserContactUtils.toUserContact(returnRequest.getUser()) : null)
                .build();
    }

    /** The notification payload of {@code event}, for its customer. */
    public static ReturnNotificationPayload toPayload(final ReturnEventDto event) {
        return ReturnNotificationPayload.builder()
                .returnUuid(event.getReturnUuid())
                .orderUuid(event.getOrderUuid())
                .userName(event.getUserContactDto() != null ? event.getUserContactDto().getName() : null)
                .trackingNumber(event.getTrackingNumber())
                .carrier(event.getCarrier() != null ? event.getCarrier().name() : null)
                .refusalReason(event.getRefusalReason())
                .refundAmount(event.getRefundAmount())
                .build();
    }
}
