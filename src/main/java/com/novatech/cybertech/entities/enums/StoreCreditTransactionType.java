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
    EXPIRE("Expiration");

    /** French label shown to the customer; the API also exposes the enum name. */
    private final String label;
}
