package com.novatech.cybertech.entities.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Movement of a customer's store credit balance ({@code StoreCreditTransactionEntity}). */
@Getter
@RequiredArgsConstructor
public enum StoreCreditTransactionType {
    /** A return refunded as store credit: a lot, valid {@code cybertech.store-credit.validity}. */
    CREDIT("Bon d'achat d'un retour"),
    /** The unspent amount of a lot past its expiry date. */
    EXPIRE("Expiration"),
    /** Part of a lot spent on an order (negative, one row per lot taken). */
    USE("Utilisé sur une commande"),
    /** Part of a USE given back to its lot: order canceled, reduced or refunded (positive). */
    RESTORE("Rendu d'une commande");

    /** French label shown to the customer; the API also exposes the enum name. */
    private final String label;
}
