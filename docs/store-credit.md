# Bon d'achat (store credit)

Livré le 2026-12-17 (TVA 2/2, lot C1 : **gagner** un bon d'achat) et le 2026-12-22 (lot C2 :
**l'utiliser** au paiement), puis le 2026-12-22 (lot C2b : **retour** d'une commande payée en partie
par bon). Spec : `docs/superpowers/specs/2026-12-17-vat-invoices-credit-notes-design.md` §7.

## Gagner

- **Origine** : un retour demandé avec `refundMethod = STORE_CREDIT` (`POST /returns`), accepté à
  l'inspection. Le montant crédité est le remboursement du retour (`refundAmount`, TTC, port compris
  sur retour total), l'avoir est émis comme pour un remboursement carte (`docs/invoices.md`).
- **Crédité à l'acceptation**, dans la même transaction ; le retour passe `REFUNDED` aussitôt
  (`docs/returns.md`, « Bon d'achat »). Un crédit par retour (`uk_store_credit_return_request`) ;
  rien n'est écrit pour un remboursement nul.
- **Validité** : 12 mois par crédit (`cybertech.store-credit.validity`), cumulable. Chaque crédit
  est un lot avec son reste (`remainingAmount`) et sa date d'expiration (`expiresAt`).
- **Solde** = somme des mouvements (`storeCreditTable`, pas de table de compte). Le solde
  **utilisable** (devis, commande) est la somme des restes des lots non échus : un lot échu que le
  job n'a pas encore traité ne se dépense plus.
- **Expiration** : `STORE_CREDIT_EXPIRATION_JOB` (chaque jour 3 h 45, heure de Paris, ShedLock) passe
  le reste des lots échus à 0 et écrit un mouvement `EXPIRE` négatif, lot par lot (un échec ne
  bloque que ce lot).

## Utiliser (lot C2)

- **Moyen de paiement, pas une remise** (bon à usages multiples) : le total, le HT et la TVA de la
  commande ne changent pas. Cumulable avec une campagne ou une récompense fidélité.
- **Devis** (`POST /order/quote`, `useStoreCredit: true`) : `storeCreditBalance` (toujours
  renseigné), `storeCreditApplied = min(solde, total)`, `amountToPay = total − storeCreditApplied`.
- **Commande** (`POST /order/place`, `useStoreCredit: true`) : le bon est dépensé dans la
  transaction de création, jusqu'au total, lots qui expirent d'abord en premier (un mouvement `USE`
  par lot). Les lots sont **verrouillés** (`SELECT … FOR UPDATE`) jusqu'à la fin de la transaction :
  deux dépenses simultanées ne prennent jamais les mêmes euros (l'expiration verrouille aussi son lot).
  `orderTable.storeCreditAmount` garde la part payée par bon.
  - **Paiement partiel** : Stripe débite `total − bon` (`OrderPaymentUtils.cardAmountDue`) ; la
    relance (`retryPayment`) aussi.
  - **Bon couvrant tout** : pas de PaymentIntent ; la commande passe `PAID` dans la même
    transaction, par la même transition que le webhook (`markPaidWithinTransaction` : `paidAt`,
    stock engagé, e-mail « paiement confirmé »).
  - Une carte enregistrée reste exigée, même pour une commande payée en entier par bon (le
    complément d'une modification passe par elle).
- **Rendu au bon** (mouvements `RESTORE`, vers les lots d'origine, ceux qui expirent le plus tard
  d'abord ; un lot garde sa date : un montant rendu à un lot déjà échu expire au passage suivant du
  job) :
  - annulation (`cancelOrder`), annulation automatique des commandes impayées, suppression
    (`deleteByUUID`), remboursement total (webhook `charge.refunded`) : tout ce que la commande
    détient, aussitôt (la part carte suit Stripe) ;
  - **modification** (`updateOrder`) : « déjà payé » = carte + bon. Une hausse est débitée sur la
    carte (le bon n'est pas redépensé). Une baisse est remboursée **d'abord sur la carte**, le reste
    rendu au bon ; sans part carte à rembourser, la commande est réglée comme à montant égal (`PAID`).
    Pendant qu'un paiement carte est en vol, cette mise à `PAID` est refusée (409
    `PAYMENT_ALREADY_COMPLETED`), sinon son webhook serait ignoré.
- **Webhook de remboursement** : une commande dont la part carte est remboursée en entier mais que le
  bon paie encore n'est pas `REFUNDED` (`OrderPaymentUtils.netPaidIncludingStoreCredit`).
- **Facture** : TTC et TVA complets, puis « Payé par bon d'achat : x € » et « Payé par carte
  bancaire : y € » (`invoiceTable.paidByStoreCredit`, exposé dans `InvoiceResponseDto`).
- **Réponses** : `OrderResponseDto.storeCreditAmount` et `cardAmount`.

## Retour d'une commande payée par bon (lot C2b)

- **Plafond** : le remboursement d'un retour se calcule comme avant, plafonné à ce qui reste payé,
  **carte et bon** (`ReturnSettlementTransactionalDelegateImp.remainingCardPaid` + `orderTable.storeCreditAmount`).
  Un retour total rembourse donc toute la commande, même payée à 100 % par bon.
- **Partage, carte d'abord** (comme `updateOrder`) : la part carte va jusqu'à ce qui reste payé par
  carte (paiements moins remboursements Stripe, moins la part carte des retours précédents encore à
  rembourser ou passés en bon) ; le reste est **rendu au bon à l'acceptation**, aux lots d'origine
  (mouvements `RESTORE`, date de validité d'origine, `restoreForOrder`). Ce montant est figé sur le
  retour : `returnRequestTable.storeCreditRestoredAmount`, exposé dans `ReturnRequestResponseDto`.
- **Retour carte** (`refundMethod = CARD`) : Stripe ne rembourse que la part carte
  (`ReturnRefundUtils.cardPartOf`, utilisé par `outstandingRefund`) ; le retour passe `REFUNDED` sur
  `charge.refunded`. **Part carte nulle** (commande payée par bon seulement, ou part carte déjà
  épuisée) : `REFUNDED` aussitôt à l'acceptation, sans Stripe, commande `RETURNED` si le retour est total.
- **Retour en bon** (`refundMethod = STORE_CREDIT`) : la part payée par bon retourne à ses lots
  d'origine, seule la part carte devient un nouveau lot de 12 mois (`creditForReturn` crédite
  `cardPartOf`).
- **Avoir** : inchangé, sur tout le remboursement (le bon est un moyen de paiement).
- **E-mail `return-refunded`** : « x € ont été rendus à ce bon d'achat, avec sa date de validité
  d'origine, et y € remboursés sur votre moyen de paiement » (ou « crédités sur votre bon d'achat ») ;
  sans part carte, plus de phrase sur le délai bancaire.

## Mouvements (`storeCreditTable`)

| Type | Montant | Champs |
|---|---|---|
| `CREDIT` | + remboursement du retour | `remainingAmount`, `expiresAt`, `returnRequestId`, description avec le numéro d'avoir |
| `EXPIRE` | − reste expiré | `lotId` (le lot expiré) |
| `USE` | − part d'un lot dépensée | `orderId`, `lotId` |
| `RESTORE` | + part rendue à un lot | `orderId`, `lotId` |

L'historique expose `orderUuid` sur `USE` / `RESTORE`.

## API

| Méthode | Chemin | Rôle | Réponse |
|---|---|---|---|
| GET | `/api/v1/services/store-credit/me` | USER, ADMIN | `balance`, `currency`, `nextExpiringAmount`, `nextExpiryAt` (zéros / null sans bon) |
| GET | `/api/v1/services/store-credit/me/history` | USER, ADMIN | page de mouvements (défaut 20, `occurredAt` desc) |
| POST | `/api/v1/services/returns` | USER | champ `refundMethod` : `CARD` (défaut) ou `STORE_CREDIT` |
| POST | `/api/v1/services/management/order/quote` | USER | champ `useStoreCredit` ; réponse `storeCreditBalance`, `storeCreditApplied`, `amountToPay` |
| POST | `/api/v1/services/management/order/place` | USER | champ `useStoreCredit` ; réponse `storeCreditAmount`, `cardAmount` |

Le retour expose `refundMethod` (`CARD` pour les retours antérieurs, colonne nulle).

## Configuration

```properties
cybertech.store-credit.validity=365d
cybertech.store-credit.expiration.job.activated=true   # false en profil test
cybertech.store-credit.expiration.job.cron=0 45 3 * * *
cybertech.store-credit.expiration.batch-size=200
```

## Schéma

`returnRequestTable.refundMethod` (nullable, null = `CARD`), `storeCreditTable` (avec `orderId`,
FK `ON DELETE SET NULL`), `orderTable.storeCreditAmount` et `invoiceTable.paidByStoreCredit` dans
`sql/databaseSchemaInitFile.sql` (pas de script de migration, pas de prod).
