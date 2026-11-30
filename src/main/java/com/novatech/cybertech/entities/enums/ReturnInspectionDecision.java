package com.novatech.cybertech.entities.enums;

/** Outcome of the inspection of a received return (admin, or the simulated auto-inspection). */
public enum ReturnInspectionDecision {
    /** RECEIVED -> ACCEPTED: restock by reason, refund, loyalty and discount adjustments. */
    ACCEPT,
    /** RECEIVED -> REFUSED_AFTER_INSPECTION with a reason: nothing refunded, products sent back. */
    REFUSE
}
