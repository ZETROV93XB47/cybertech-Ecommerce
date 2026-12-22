package com.novatech.cybertech.entities.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * What an admin alert e-mail ({@code AdminAlertService}) is about: a refund nobody will retry on
 * its own, to settle by hand (see {@code docs/returns.md}, "Alertes admin").
 */
@Getter
@RequiredArgsConstructor
public enum AdminAlertType {

    /** The retries of the refund of an accepted return gave up ({@code cybertech.returns.refund-max-attempts}). */
    RETURN_REFUND_ABANDONED("Remboursement d'un retour abandonné",
            "Relancez-le (POST /admin/returns/{uuid}/retry-refund) une fois la cause corrigée, ou remboursez le client autrement puis "
                    + "déclarez-le (POST /admin/returns/{uuid}/refunded-manually)."),

    /** Stripe accepted the refund of a return, then reported it failed ({@code refund.failed}): the return is open again. */
    RETURN_REFUND_FAILED("Remboursement d'un retour échoué après acceptation par Stripe",
            "La banque du client a refusé le remboursement (carte fermée ou expirée le plus souvent) : l'argent est revenu sur le solde "
                    + "Stripe. Remboursez le client autrement puis déclarez-le (POST /admin/returns/{uuid}/refunded-manually), ou relancez-le "
                    + "(POST /admin/returns/{uuid}/retry-refund) si la carte est de nouveau valable."),

    /** Stripe reported failed a refund that is not one of a return (order cancelled or reduced). */
    ORDER_REFUND_FAILED("Remboursement d'une commande échoué après acceptation par Stripe",
            "La banque du client a refusé le remboursement d'une commande annulée ou modifiée : l'argent est revenu sur le solde Stripe. "
                    + "Remboursez le client autrement (le statut de la commande n'a pas été changé).");

    /** Subject line (after the admin prefix) and title of the e-mail. */
    private final String title;

    /** What the admin should do. */
    private final String action;
}
