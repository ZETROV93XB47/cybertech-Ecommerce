package com.novatech.cybertech.entities.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * How an accepted return is refunded, chosen by the customer when requesting it (lot C of the
 * VAT 2/2 spec). For a withdrawal the law requires the original payment method unless the
 * customer expressly agrees otherwise: choosing {@link #STORE_CREDIT} is that agreement.
 */
@Getter
@RequiredArgsConstructor
public enum RefundMethod {
    /** Default: refunded on the order's card through Stripe. */
    CARD("Remboursement sur la carte"),
    /** Credited to the customer's store credit balance at once, valid 12 months. */
    STORE_CREDIT("Bon d'achat");

    /** French label shown to the customer; the API also exposes the enum name. */
    private final String label;
}
