# Bon d'achat (store credit)

Livré le 2026-12-17 (TVA 2/2, lot C1 : **gagner** un bon d'achat). Spec :
`docs/superpowers/specs/2026-12-17-vat-invoices-credit-notes-design.md` §7. L'**utilisation** du bon
au paiement (devis, commande, paiement partiel Stripe, annulation, modification) est le lot C2.

## Règles

- **Origine** : un retour demandé avec `refundMethod = STORE_CREDIT` (`POST /returns`), accepté à
  l'inspection. Le montant crédité est le remboursement du retour (`refundAmount`, TTC, port compris
  sur retour total), l'avoir est émis comme pour un remboursement carte (`docs/invoices.md`).
- **Crédité à l'acceptation**, dans la même transaction ; le retour passe `REFUNDED` aussitôt
  (`docs/returns.md`, « Bon d'achat »). Un crédit par retour (`uk_store_credit_return_request`) ;
  rien n'est écrit pour un remboursement nul.
- **Validité** : 12 mois par crédit (`cybertech.store-credit.validity`), cumulable. Chaque crédit
  est un lot avec son reste (`remainingAmount`) et sa date d'expiration (`expiresAt`).
- **Solde** = somme des mouvements (`storeCreditTable`, pas de table de compte).
- **Expiration** : `STORE_CREDIT_EXPIRATION_JOB` (chaque jour 3 h 45, heure de Paris, ShedLock) passe
  le reste des lots échus à 0 et écrit un mouvement `EXPIRE` négatif, lot par lot (un échec ne
  bloque que ce lot).
- **Fiscalité** (pour le lot C2) : bon à usages multiples = moyen de paiement ; il ne réduit pas la
  base de TVA. La facture d'une commande payée en partie par bon montrera le TTC complet puis
  « payé par bon d'achat : x € ».

## Mouvements (`storeCreditTable`)

| Type | Montant | Champs |
|---|---|---|
| `CREDIT` | + remboursement du retour | `remainingAmount`, `expiresAt`, `returnRequestId`, description avec le numéro d'avoir |
| `EXPIRE` | − reste expiré | `lotId` (le lot expiré) |

(`USE` / `RESTORE` arriveront avec le lot C2.)

## API

| Méthode | Chemin | Rôle | Réponse |
|---|---|---|---|
| GET | `/api/v1/services/store-credit/me` | USER, ADMIN | `balance`, `currency`, `nextExpiringAmount`, `nextExpiryAt` (zéros / null sans bon) |
| GET | `/api/v1/services/store-credit/me/history` | USER, ADMIN | page de mouvements (défaut 20, `occurredAt` desc) |
| POST | `/api/v1/services/returns` | USER | champ `refundMethod` : `CARD` (défaut) ou `STORE_CREDIT` |

Le retour expose `refundMethod` (`CARD` pour les retours antérieurs, colonne nulle).

## Configuration

```properties
cybertech.store-credit.validity=365d
cybertech.store-credit.expiration.job.activated=true   # false en profil test
cybertech.store-credit.expiration.job.cron=0 45 3 * * *
cybertech.store-credit.expiration.batch-size=200
```

## Schéma

`returnRequestTable.refundMethod` (nullable, null = `CARD`) et `storeCreditTable` ajoutés à
`sql/databaseSchemaInitFile.sql` (pas de script de migration, pas de prod).
