package com.novatech.cybertech.dto.data;

import com.novatech.cybertech.entities.enums.AdminAlertType;
import lombok.Builder;
import lombok.Value;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** Content of an admin alert e-mail; fields that do not apply to its type are null. */
@Value
@Builder
public class AdminAlertDto {

    AdminAlertType type;
    UUID orderUuid;
    /** The return, for the {@code RETURN_*} types. */
    UUID returnUuid;
    String customerEmail;
    /** Amount the customer still has to get back, VAT included. */
    BigDecimal amount;
    /** Failed refund requests so far, for {@code RETURN_REFUND_ABANDONED}. */
    Integer attempts;
    /** Last error, or Stripe's {@code failure_reason}. */
    String error;
    LocalDateTime occurredAt;
}
