# Outbox des paiements Stripe

Livré le 2026-11-30. Garantit qu'un résultat de paiement accepté par le webhook Stripe finit
toujours par être appliqué à la commande, même si l'application s'arrête au mauvais moment.

## Le problème corrigé

Le webhook `payment_intent.succeeded` passait le paiement en `SUCCESS`, inscrivait l'événement
dans `processedWebhookEvent` (anti-doublon) puis publiait `PaymentSucceededEvent`. La commande ne
passait en `PAID` qu'ensuite, dans un listener `@Async` + `AFTER_COMMIT`. Si la JVM s'arrêtait,
si l'exécuteur asynchrone refusait la tâche ou si le listener levait une exception, l'événement
était perdu : Stripe avait reçu son 200 et l'événement était marqué traité, donc jamais renvoyé.
Le client était débité et la commande restait `AWAITING_PAYMENT` pour toujours (le batch
d'annulation ne vise que `PAYMENT_FAILED`). Même chose pour l'échec (`PAYMENT_FAILED`, stock
libéré) et le remboursement (`REFUNDED`).

## Le circuit

```
 webhook Stripe (une transaction)                     après commit
 ┌──────────────────────────────────────┐
 │ paiement SUCCESS / FAILED            │   PaymentSucceededEvent(outboxUuid)
 │ ligne processedWebhookEvent          │ ─────────────────────────────► listener @Async
 │ ligne paymentOutboxTable  PENDING    │                                 │
 └──────────────────────────────────────┘                                 ▼
                                                   une transaction : verrou sur la ligne,
                                                   commande PAID (délégué existant), ligne DONE
                    │ listener jamais exécuté ou en échec
                    ▼
 PaymentOutboxRecoveryTasklet (toutes les minutes, ShedLock)
   1. lignes PENDING dont nextAttemptAt est passé → même traitement, une transaction par ligne
   2. rattrapage : commandes AWAITING_PAYMENT / PAYMENT_FAILED dont le dernier paiement est
      SUCCESS sans ligne SUCCEEDED → ligne backfill_<pi> créée puis traitée (WARN par commande)
```

- La ligne d'outbox est écrite dans la même transaction que le changement du paiement et la
  ligne anti-doublon : si Stripe reçoit 200, le résultat est en base.
- Le listener traite la ligne par son uuid et la passe `DONE` dans la même transaction que le
  changement de la commande (`OrderPaymentConfirmationTransactionalDelegate`, désormais en
  `REQUIRED` pour rejoindre cette transaction).
- Le listener et le job verrouillent la ligne (`SELECT … FOR UPDATE`). Le second attend, voit la
  ligne `DONE` et ne fait rien. Les gardes d'état du délégué restent en place : une commande déjà
  payée ou terminée ignore un succès ou un échec, une commande déjà remboursée ignore un
  remboursement.
- Les notifications (`OrderPaymentConfirmedEvent` : email, Web Push) partent après le commit de
  cette transaction, une seule fois, que la ligne soit appliquée par le listener ou par le job.

## Table `paymentOutboxTable`

| Colonne | Rôle |
|---|---|
| `eventType` | `SUCCEEDED`, `FAILED`, `REFUNDED` |
| `status` | `PENDING`, `DONE`, `FAILED` (enum `OutboxStatus`, partagé avec `keycloak_outbox`) |
| `stripeEventId` | id de l'événement Stripe (`evt_…`), ou `backfill_<pi_…>` ; unique |
| `stripeObjectId` | `data.object.id` : `pi_…` (paiement) ou `ch_…` (remboursement) |
| `orderUuid` | `metadata.order_uuid` brut de l'événement (pas de clé étrangère : la ligne sert d'historique) |
| `attempts`, `lastError` | échecs déjà enregistrés |
| `nextAttemptAt` | moment à partir duquel le job peut prendre la ligne |
| `processedAt` | moment où la ligne est passée `DONE` |

Migration : `src/main/resources/sql/migrations/2026-11-30-payment-outbox.sql` (nouvelle table
seule). **À passer avant le déploiement en prod** (`ddl-auto=validate`).

## Échecs et reprises

- Un échec (hors conflit de verrou optimiste) annule la transaction, puis est enregistré dans une
  nouvelle transaction : `attempts + 1`, `lastError`, `nextAttemptAt = maintenant + délai`. Le
  délai double à chaque échec (1 min, 2 min, 4 min… plafonné à 1 h).
- Après 10 échecs, la ligne passe `FAILED` avec un log ERROR : à reprendre à la main (la commande
  et le paiement sont identifiés dans la ligne).
- Un conflit de verrou optimiste (`cancelOrder` / `updateOrder` en même temps) n'est pas compté :
  le listener réessaie tout de suite (`@Retryable`), le job au passage suivant.

## Propriétés (valeurs par défaut dans le code)

| Propriété | Défaut | Rôle |
|---|---|---|
| `cybertech.payment.outbox.job.activated` | `true` | job actif (désactivé dans le profil `test`) |
| `cybertech.payment.outbox.job.cron` | `30 * * * * *` | toutes les minutes |
| `cybertech.payment.outbox.grace-delay` | `1m` | délai laissé au listener avant que le job ne prenne une ligne ; aussi l'ancienneté minimale d'un paiement pour le rattrapage |
| `cybertech.payment.outbox.retry-backoff` | `1m` | délai avant la 2e tentative |
| `cybertech.payment.outbox.max-retry-backoff` | `1h` | plafond du délai |
| `cybertech.payment.outbox.max-attempts` | `10` | tentatives avant `FAILED` |
| `cybertech.payment.outbox.batch-size` | `50` | lignes (et commandes à rattraper) par passage |

## Stock réservé pendant l'attente

Une commande dont le dernier paiement est `SUCCESS` mais qui n'est pas encore `PAID` garde
désormais sa réservation de stock : ni l'expiration Redis (`RedisExpirationListener`, 5 min) ni
le batch `CleanUpExpiredStockReservationsTasklet` (7 min) ne la libèrent. Avant, une réservation
expirait au bout de 5 min et le passage en `PAID` ne retrouvait plus rien à valider : le stock
n'était jamais décrémenté pour une commande payée, ce qui permettait de revendre les mêmes unités.

## Points d'attention

- Le rattrapage passe aussi en `PAID` une commande dont le paiement a réussi immédiatement à la
  création mais dont le webhook n'arrive jamais (par exemple `stripe listen` arrêté en local).
  Si le webhook arrive ensuite, il trouve la commande déjà payée et ne fait rien.
- Une commande rattrapée longtemps après le paiement a souvent perdu sa réservation de stock
  (expirée avant ce correctif) : le passage en `PAID` logue alors `commitStock called but no
  ACTIVE reservation` et le stock de ces produits n'est pas décrémenté. À corriger à la main si
  besoin.
- Une ligne `FAILED` n'est pas rattrapée automatiquement (le rattrapage exclut les paiements qui
  ont déjà une ligne `SUCCEEDED`, quel que soit son statut).
