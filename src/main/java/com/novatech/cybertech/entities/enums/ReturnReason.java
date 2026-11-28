package com.novatech.cybertech.entities.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Why the customer sends products back. */
@Getter
@RequiredArgsConstructor
public enum ReturnReason {
    /** Legal 14-day withdrawal right: approved immediately, no admin decision. */
    WITHDRAWAL("Droit de rétractation"),
    DEFECTIVE("Produit défectueux"),
    WRONG_ITEM("Erreur de produit"),
    DAMAGED_IN_TRANSIT("Endommagé pendant la livraison");

    /** French label shown to the customer; the API also exposes the enum name. */
    private final String label;
}
