package com.novatech.cybertech.entities.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Lifecycle of a product return ({@code ReturnRequestEntity}):
 * {@code REQUESTED → APPROVED | REJECTED}, {@code APPROVED → RECEIVED} (simulated transit),
 * then {@code RECEIVED → ACCEPTED | REFUSED_AFTER_INSPECTION} and {@code ACCEPTED → REFUNDED}.
 */
@Getter
@RequiredArgsConstructor
public enum ReturnStatus {
    /** Waiting for an admin decision (every reason except {@link ReturnReason#WITHDRAWAL}). */
    REQUESTED("Demandé"),
    /** Return label issued: the customer can send the parcel. */
    APPROVED("Accepté, en attente du colis"),
    /** Refused by an admin before shipping, with a reason. Its quantities can be returned again. */
    REJECTED("Refusé"),
    /** The parcel reached the warehouse ({@code cybertech.returns.transit-delay} after approval). */
    RECEIVED("Colis reçu"),
    /** Inspection passed: the refund follows. */
    ACCEPTED("Retour validé"),
    /** Inspection failed: the products are sent back to the customer, no refund. */
    REFUSED_AFTER_INSPECTION("Refusé après inspection"),
    /** Refunded: the return is over. */
    REFUNDED("Remboursé");

    /** French label shown to the customer; the API also exposes the enum name. */
    private final String label;
}
