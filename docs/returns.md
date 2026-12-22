# Retours produit

Session 1 sur 3 (2026-11-28) : demande de retour, décision admin, transit simulé, réception.
Session 2 sur 3 (2026-11-30) : inspection (admin ou simulée), calcul et remboursement Stripe,
remise en stock, fidélité, remise, statut `RETURNED`, notifications.
Session 3 sur 3 (2026-12-22) : suivi admin des remboursements en échec, prompt front
(`docs/front/prompt-retours-bon-achat-factures.md`). Postman et bon d'achat faits entre-temps.

## Le circuit

```
                 WITHDRAWAL                    batch : transit (1 h)    batch : inspection (10 min)
 commande  ──► REQUESTED ──► APPROVED ─────────────────► RECEIVED ──┬─► ACCEPTED ──► REFUNDED
 DELIVERED        │  admin approve ▲                     ou admin   │   (remboursement   (charge.refunded
                  │                                     /inspect    │    demandé à Stripe)  Stripe)
                  └─ admin reject ─► REJECTED                       └─► REFUSED_AFTER_INSPECTION
```

`ReturnStatus` (libellé français exposé dans `statusLabel`) :

| Statut | Libellé | Quand |
|---|---|---|
| `REQUESTED` | Demandé | demande d'un motif autre que la rétractation |
| `APPROVED` | Accepté, en attente du colis | rétractation, ou admin `approve` |
| `REJECTED` | Refusé | admin `reject` |
| `RECEIVED` | Colis reçu | transit simulé terminé |
| `ACCEPTED` | Retour validé | inspection réussie : remboursement calculé et demandé |
| `REFUSED_AFTER_INSPECTION` | Refusé après inspection | inspection refusée, rien n'est remboursé |
| `REFUNDED` | Remboursé | Stripe a confirmé le remboursement (`charge.refunded`) |

`ReturnReason` (libellé dans `reasonLabel`) : `WITHDRAWAL` (Droit de rétractation),
`DEFECTIVE` (Produit défectueux), `WRONG_ITEM` (Erreur de produit), `DAMAGED_IN_TRANSIT`
(Endommagé pendant la livraison).

La commande reste `DELIVERED` pendant tout le circuit. Elle passe `RETURNED` quand le
remboursement du retour qui complète le retour de toutes ses unités est confirmé (retour total).
Après un retour partiel, elle reste `DELIVERED` : d'autres lignes peuvent encore être retournées.

## Règles d'une demande

1. La commande appartient à l'appelant : sinon 403 `ORDER_DOESNT_BELONGS_TO_USER`, comme les
   autres endpoints de commande (404 `ORDER_NOT_FOUND` si elle n'existe pas).
2. Elle est `DELIVERED` : sinon 409 `ORDER_NOT_RETURNABLE`.
3. Au plus `cybertech.returns.window` (14 jours) après `deliveredAt`, bornes comprises : sinon
   409 `RETURN_WINDOW_EXPIRED`. Une commande livrée sans `deliveredAt` (livrée avant l'existence
   de la colonne) est hors délai.
4. Au moins une ligne, quantités > 0 (400 `INVALID_REQUEST`). Chaque ligne est une ligne de la
   commande (`orderItems[].orderItemUuid` de la réponse commande), sinon 400
   `RETURN_ITEM_NOT_IN_ORDER`. La même ligne envoyée deux fois est additionnée.
5. Par ligne : quantité demandée ≤ quantité commandée − unités déjà dans les autres retours de
   la commande, sauf ceux `REJECTED` (un refus rend les unités). Sinon 409
   `RETURN_QUANTITY_EXCEEDED` (le message donne le reste disponible). Un retour `RECEIVED` compte.
6. Concurrence : la ligne de la commande est verrouillée (`SELECT ... FOR UPDATE`,
   `OrderRepository#lockByUuid`) par la toute première requête de la transaction. Deux demandes
   simultanées sur la même commande passent l'une après l'autre ; la seconde voit la première et
   ne peut pas dépasser la quantité commandée (couvert par `ReturnFlowIT` sur MySQL réel).
7. `WITHDRAWAL` est `APPROVED` tout de suite (`approvedAt`, numéro de suivi). Les autres motifs
   restent `REQUESTED` jusqu'à la décision d'un admin.
8. Le transporteur du retour est celui de la commande (`shippingProvider`). Le numéro de suivi
   est simulé : `RET-<transporteur>-<12 caractères hexadécimaux>` (ex. `RET-DHL-1A2B3C4D5E6F`),
   émis par `ShippingProviderService#createReturnTrackingNumber` ; colonne unique.
9. Commentaire facultatif, 1 000 caractères au plus.
10. Les frais de retour sont offerts : rien n'est retenu sur le remboursement.
11. `refundMethod` (2026-12-17, TVA 2/2 lot C1) : `CARD` (défaut si absent) ou `STORE_CREDIT`.
    Pour une rétractation, la loi impose le même moyen de paiement sauf accord exprès du client :
    choisir `STORE_CREDIT` vaut cet accord (case à cocher côté front). Voir « Bon d'achat ».

## Inspection

`RECEIVED → ACCEPTED | REFUSED_AFTER_INSPECTION`, uniquement depuis `RECEIVED` (sinon 409
`INVALID_RETURN_STATUS_TRANSITION`). Une transaction par retour
(`ReturnSettlementTransactionalDelegate`, `REQUIRES_NEW`) qui verrouille d'abord la commande, comme
la demande : deux inspections de la même commande (admin et simulation, ou deux retours) passent
l'une après l'autre.

- **Refus** : `refusalReason` (obligatoire, ≤ 500), `inspectedAt`, `items[].restocked = false`
  (les articles sont renvoyés au client). Rien n'est remboursé.
- **Acceptation** (`inspectedAt`, `acceptedAt`) :
  1. remboursement calculé (voir plus bas) et figé : `refundAmount`, `refundShippingAmount`,
     `vatBreakdown`, `totalReturn` ;
  2. remise en stock selon le motif : `WITHDRAWAL` et `WRONG_ITEM` sont remis en vente
     (`items[].restocked = true`, le stock du produit augmente, ce qui déclenche aussi les alertes
     « de nouveau en stock ») ; `DEFECTIVE` et `DAMAGED_IN_TRANSIT` ne le sont pas
     (`restocked = false`) ;
  3. fidélité, si les points de la commande ont été crédités (ligne `EARN`) : retrait de
     `floor(montant produits remboursé)` points (frais de port exclus, comme le gain), cumulé sur
     les retours de la commande et borné aux points gagnés. Les points sont pris dans les lots qui
     expirent en premier et le solde ne descend jamais sous 0 : ce qui manque est noté dans la
     description de la transaction (`RETURN`, une par retour, visible dans l'historique fidélité).
     Sur un retour total, les points dépensés sur la commande (récompense) sont rendus
     (`restoreRedeemedPoints`, idempotent) ;
  4. après le commit, `ReturnRefundListener` demande le remboursement à Stripe (jamais dans la
     transaction), clé d'idempotence `return-<uuidDuRetour>`. La ligne de paiement `REFUND` est
     liée à la commande et au paiement remboursé.

### Inspection simulée

`AutoInspectReturnsTasklet` (étape 2 de `RETURNS_UPDATE_JOB`), active par défaut
(`cybertech.returns.auto-inspection.enabled=true`), **désactivée en prod**
(`application-prod.properties` et chart Helm `jobs.returns.autoInspectionEnabled: false`) où un
admin inspecte. Un retour `RECEIVED` depuis plus de `cybertech.returns.inspection-delay` (10 min)
est inspecté par une règle déterministe (`ReturnInspectionSimulationUtils`) :

- le commentaire du client contient `#REFUSE` (casse indifférente) → refusé, motif
  « Article non conforme à l'inspection (simulation) » ;
- sinon → accepté.

Pour tester un refus : créer un retour avec le commentaire `#REFUSE colis abîmé`.

## Calcul du remboursement

`ReturnRefundCalculationUtils` (fonction pure) :

1. La remise de la commande (`discountAmount` : campagne ou récompense fidélité) est répartie sur
   ses lignes au prorata de leur montant brut (`prix unitaire × quantité`), plus petite ligne
   d'abord, arrondi au centime `HALF_UP` ; la dernière ligne prend le reste.
2. Les unités retournées d'une ligne valent `net(déjà réglées + retournées) − net(déjà réglées)`
   avec `net(k) = round(netLigne × k / quantité)` et `net(quantité) = netLigne` : des retours
   partiels successifs d'une ligne totalisent exactement son montant net.
3. **Retour total** (toutes les unités de toutes les lignes acceptées, ce retour compris) : les
   frais de port sont remboursés aussi, et le remboursement est exactement ce qui reste payé sur
   la commande (absorbe les centimes d'écart).
4. Sinon : montant produits, plafonné à ce qui reste payé (remboursements d'une modification de
   commande ou de retours précédents déjà déduits). `refundShippingAmount = 0`.
5. TVA : `VatCalculationUtils` sur les unités retournées (taux figés des lignes), port au taux
   principal.

Exemple : commande A 1 × 400,00 € + B 2 × 50,00 € = 500,00 €, remise 50,00 €, port 10,00 €,
payé 460,00 €.

- Répartition de la remise : B (100 €, la plus petite) `50 × 100 / 500 = 10,00`, A le reste
  `40,00`. Nets : A 360,00, B 90,00.
- Retour 1 : 1 × B → `net(1) − net(0) = 45,00 €`. Partiel, port non remboursé ; 45 points retirés.
  La commande reste `DELIVERED`.
- Retour 2 : A + 1 × B → toutes les unités sont rendues : retour total, remboursement
  `460,00 − 45,00 = 415,00 €` (`360 + 45 + 10` de port, `refundShippingAmount = 10,00`).
  Après confirmation Stripe : commande `RETURNED`, `returnedAmount = 460,00`, utilisation de la
  remise libérée, points de récompense rendus.

## Bon d'achat (`refundMethod = STORE_CREDIT`)

À l'acceptation : même calcul, même avoir, puis le montant crédite le bon d'achat du client
(`StoreCreditService#creditForReturn`, lot valable 12 mois, `docs/store-credit.md`) et le retour
passe **`REFUNDED` aussitôt** (`refundedAt` = `acceptedAt`, `refundRequestedAt` reste null) : aucun
remboursement Stripe, pas d'attente de `charge.refunded`. Même effet qu'un remboursement carte
confirmé : `returnedAmount` de la commande augmenté, commande `RETURNED` sur retour total,
notification `RETURN_REFUNDED` (l'e-mail dit « crédité sur votre bon d'achat »). Pour les retours
suivants de la commande, « ce qui reste payé » retire les montants passés en bon d'achat (la
carte, elle, n'a rien vu passer).

## Commande payée en partie par bon d'achat (lot C2b)

« Ce qui reste payé » compte la carte **et** le bon encore appliqué à la commande. Le remboursement
va d'abord sur la carte, jusqu'à ce qui reste payé par carte ; le reste est rendu au bon à
l'acceptation, aux lots d'origine (`storeCreditRestoredAmount` sur le retour). Stripe ne rembourse
que la part carte ; sans part carte, le retour passe `REFUNDED` aussitôt. Détails :
`docs/store-credit.md`, « Retour d'une commande payée par bon ».

## Remboursement et confirmation

- `PaymentService#refundWithIdempotencyKey` : un appel Stripe par paiement capturé (le plus
  récent d'abord, sa part plafonnée à ce qui reste remboursable dessus). Clé `return-<uuid>` pour
  le dernier paiement capturé, `return-<uuid>-<idPaiement>` pour un paiement plus ancien (commande
  modifiée et payée deux fois). Un remboursement déjà effectif pour la clé n'est pas redemandé.
- Le webhook `charge.refunded` (outbox → `handleRefundWithinTransaction`) d'une commande
  `DELIVERED` marque `REFUNDED` (`refundedAt`) les retours `ACCEPTED` dont tous les remboursements
  sont effectifs, ajoute leur montant à `returnedAmount` de la commande et la passe `RETURNED`
  sur un retour total. Sur une commande `DELIVERED` ou `RETURNED`, le chemin générique
  (`REFUNDED`, libération du stock réservé, points) n'est jamais pris : le stock et la fidélité
  ont déjà été traités à l'acceptation. Les autres statuts gardent le comportement existant.
- La libération de l'utilisation de remise (`RETURNED` ajouté aux statuts libérés) a lieu au
  passage `RETURNED`, donc à la confirmation du remboursement du retour total.

### Reprises (`RetryReturnRefundsTasklet`, étape 3)

- Un retour `ACCEPTED` depuis plus de `cybertech.returns.refund-retry-delay` (5 min) dont Stripe
  n'a pas accepté le remboursement (erreur, Stripe indisponible) est redemandé avec la même clé :
  Stripe ne rembourse jamais deux fois. `refundAttempts` et `refundLastError` sont mis à jour ;
  après `cybertech.returns.refund-max-attempts` (5) échecs, le retour n'est plus repris (log
  ERROR, remboursement à faire à la main).
- Un remboursement accepté (`SUCCESS`) depuis plus de `cybertech.returns.refund-confirmation-delay`
  (1 h) sans `charge.refunded` (webhook perdu, `stripe listen` arrêté) est confirmé localement,
  comme l'aurait fait le webhook. Stripe n'est pas rappelé : passé les 24 h de la clé
  d'idempotence, un nouvel appel créerait un second remboursement. Un remboursement `PROCESSING`
  attend son webhook.

### Suivi admin des remboursements en échec (session 3)

- `GET /admin/returns/refund-failures` : retours `ACCEPTED` (remboursement carte) dont Stripe n'a
  pas accepté le remboursement après au moins un échec, les plus anciennement acceptés d'abord.
  Chaque ligne : `returnUuid`, `orderUuid`, `customerEmail`, `refundAmount`,
  `outstandingCardRefund` (part carte restant à rembourser), `refundAttempts`, `maxAttempts`,
  `abandoned` (le job a abandonné), `refundLastError`, `acceptedAt`.
- `POST /admin/returns/{uuid}/retry-refund` : remet `refundAttempts` à 0 et redemande le
  remboursement tout de suite, avec les mêmes clés d'idempotence (Stripe ne rembourse jamais deux
  fois), sauf après un `refund.failed` : nouvelle série de clés (voir plus bas). Nouvel échec :
  compté comme d'habitude, le job reprend une nouvelle série.
- `POST /admin/returns/{uuid}/refunded-manually` (`{"note": "..."}`, 1 à 500 caractères) : le
  client a été remboursé hors Stripe (virement, tableau de bord Stripe). Le retour passe
  `REFUNDED` (`manualRefundNote`, `refundedManually = true` dans la réponse), `returnedAmount`
  augmenté, commande `RETURNED` sur retour total, e-mail `RETURN_REFUNDED`. Rien n'est envoyé à
  Stripe. Commande verrouillée puis retour (même ordre que le règlement et le webhook).
- 409 `INVALID_RETURN_STATUS_TRANSITION` pour les deux actions si le retour n'est pas `ACCEPTED`,
  s'il est remboursé en bon d'achat, ou si Stripe a déjà accepté le remboursement (attendre sa
  confirmation) ; 404 `RETURN_REQUEST_NOT_FOUND` s'il n'existe pas.

### Remboursement refusé par la banque (`refund.failed`)

Stripe accepte presque toujours un remboursement carte sur-le-champ (`succeeded`), puis la banque
du client peut le refuser des jours plus tard (carte fermée ou expirée) : l'argent revient sur le
solde Stripe et Stripe envoie `refund.failed` (`failure_reason` : `expired_or_canceled_card`,
`lost_or_stolen_card`, `unknown`...). Le webhook (`RefundFailureService`, dans sa transaction) :

- retrouve la ligne REFUND par l'identifiant du remboursement (`re_...`) ; inconnue : événement
  d'une autre intégration du compte Stripe partagé, ignoré et non enregistré. Déjà `FAILED` /
  `CANCELED` : doublon, rien ne change ;
- verrouille la commande, passe la ligne `FAILED` (elle ne compte plus dans les montants
  remboursés) ;
- remboursement d'un retour (clé `return-<uuid>...`) : le retour redevient `ACCEPTED` avec son
  remboursement à redemander (`refundRequestedAt` nul), qu'il ait été `ACCEPTED` en attente ou déjà
  `REFUNDED` (alors `refundedAt` effacé, `returnedAmount` de la commande diminué, commande
  `RETURNED` → `DELIVERED` pour un retour total : le règlement suivant les remet). `refundAttempts`
  est mis au maximum, sans relance automatique (la même carte refuserait encore),
  `refundLastError` donne la raison de Stripe, `refundGeneration` + 1. Le retour apparaît dans
  `GET /admin/returns/refund-failures`, marqué `abandoned`. E-mail / SMS / Web Push
  `RETURN_REFUND_FAILED` au client, alerte admin `RETURN_REFUND_FAILED` ;
- autre remboursement (commande annulée ou réduite) : alerte admin `ORDER_REFUND_FAILED`
  seulement, le statut de la commande ne change pas.

Ensuite l'admin rembourse autrement puis `refunded-manually`, ou relance (`retry-refund`) si la
carte est de nouveau valable. La relance utilise une nouvelle série de clés d'idempotence
(`return-<uuid>-r<refundGeneration>`) : sous l'ancienne clé, Stripe rejouerait pendant 24 h le
remboursement échoué au lieu d'en créer un. Aucun risque de double remboursement : le
remboursement échoué n'a rien versé. Un retour réglé à la main n'est jamais rouvert (alerte
admin seulement).

En mode test Stripe, la carte `4000 0000 0000 5126` donne un remboursement qui échoue après coup.
`stripe listen` transmet `refund.failed` sans réglage ; un endpoint configuré dans le tableau de
bord Stripe doit l'avoir dans ses événements.

### Alertes admin

E-mail `[Cybertech admin] Action requise : <titre>` (`templates/email/admin-alert.html`) à chaque
adresse de `cybertech.admin.alert.recipients` (liste séparée par des virgules ; vide : rien
envoyé, log WARN), après le commit (`AdminAlertListener`) :

| Type | Quand |
|---|---|
| `RETURN_REFUND_ABANDONED` | la reprise atteint `refund-max-attempts` échecs (une fois par série : une relance admin en ouvre une nouvelle) |
| `RETURN_REFUND_FAILED` | `refund.failed` d'un remboursement de retour, retour rouvert |
| `ORDER_REFUND_FAILED` | `refund.failed` d'un autre remboursement, ou d'un retour non rouvert (réglé à la main) |

Contenu : retour, commande, e-mail du client, montant restant à rembourser, tentatives, erreur,
date et action à mener. Pas de relance : un envoi en échec est loggé en ERROR, le retour reste
dans la liste admin.

## Notifications

Email ou SMS sur le canal du client, plus Web Push à chaque navigateur abonné, après le commit
(`NotificationListener`, `WebPushNotificationListener`, via `NotificationRetryableDelivery`) :

| Type | Quand | Objet de l'email | Web Push |
|---|---|---|---|
| `RETURN_APPROVED` | retour approuvé (rétractation à la demande, ou admin) | Votre retour est accepté - Cybertech | « Retour accepté » : déposez le colis chez `<transporteur>`, suivi `<numéro>`. |
| `RETURN_RECEIVED` | colis reçu | Nous avons reçu votre colis retour - Cybertech | « Colis retour reçu » : il va être inspecté. |
| `RETURN_REFUSED` | refus après inspection | Votre retour a été refusé après inspection - Cybertech | « Retour refusé » : `<motif>` |
| `RETURN_REFUNDED` | remboursement confirmé | Votre retour a été remboursé - Cybertech | « Retour remboursé » : `<montant>` €. |
| `RETURN_REFUND_FAILED` | `refund.failed` : la banque a refusé le remboursement | Le remboursement de votre retour n'a pas abouti - Cybertech | « Remboursement non abouti » : votre banque a refusé le remboursement de `<part carte>` €. |

Gabarits : `templates/email/return-{approved,received,refused,refunded,refund-failed}.html`. Le Web Push ouvre
la commande.

## API

Client (rôle `USER` ou `ADMIN`) :

| Méthode | Chemin | Réponses |
|---|---|---|
| `POST` | `/api/v1/services/returns` | 201 `ReturnRequestResponseDto` ; 400 `INVALID_REQUEST` / `RETURN_ITEM_NOT_IN_ORDER` ; 403 `ORDER_DOESNT_BELONGS_TO_USER` ; 404 `ORDER_NOT_FOUND` ; 409 `ORDER_NOT_RETURNABLE` / `RETURN_WINDOW_EXPIRED` / `RETURN_QUANTITY_EXCEEDED` |
| `GET` | `/api/v1/services/returns/mine` | 200, page de mes retours, tous statuts (défaut `size=20`, `sort=requestedAt,desc`) |
| `GET` | `/api/v1/services/returns/{uuid}` | 200 ; 404 `RETURN_REQUEST_NOT_FOUND` (inconnu ou retour d'un autre client) |

Corps du `POST` :

```json
{
  "orderUuid": "…",
  "items": [{ "orderItemUuid": "…", "quantity": 1 }],
  "reason": "WITHDRAWAL",
  "comment": "facultatif"
}
```

Admin (rôle `ADMIN`) :

| Méthode | Chemin | Réponses |
|---|---|---|
| `GET` | `/api/v1/services/admin/returns?status=REQUESTED&status=…` | 200, page (filtre facultatif, défaut `size=20`, `sort=requestedAt,desc`) |
| `POST` | `/api/v1/services/admin/returns/{uuid}/approve` | 200 ; 404 `RETURN_REQUEST_NOT_FOUND` ; 409 `INVALID_RETURN_STATUS_TRANSITION` (pas `REQUESTED`) / `CONCURRENT_MODIFICATION` |
| `POST` | `/api/v1/services/admin/returns/{uuid}/reject` corps `{ "reason": "…" }` (obligatoire, ≤ 500) | 200 ; 400 `INVALID_REQUEST` ; 404 ; 409 comme ci-dessus |
| `POST` | `/api/v1/services/admin/returns/{uuid}/inspect` corps `{ "decision": "ACCEPT" \| "REFUSE", "refusalReason": "…" }` (motif obligatoire sur `REFUSE`, ≤ 500) | 200 ; 400 `INVALID_REQUEST` ; 404 ; 409 `INVALID_RETURN_STATUS_TRANSITION` (pas `RECEIVED`) / `CONCURRENT_MODIFICATION` |

`ReturnRequestResponseDto` : `uuid`, `orderUuid`, `status` + `statusLabel`, `reason` +
`reasonLabel`, `comment`, `items[]` (`orderItemUuid`, `productUuid`, `productName`, `quantity`,
`unitPrice` payé TTC, `restocked`), `trackingNumber`, `carrier`, `requestedAt`, `approvedAt`,
`rejectedAt`, `rejectionReason`, `receivedAt`, `inspectedAt`, `acceptedAt`, `refusalReason`,
`refundAmount`, `refundShippingAmount`, `totalReturn`, `vatBreakdown[]` (`rate`, `taxableAmount`,
`vatAmount`, `amountInclTax`), `refundedAt` (champs absents à `null`).

`OrderResponseDto` gagne `returnedAmount` (remboursements de retours confirmés, 0 sans retour,
compté aussi dans `refundedAmount`). L'historique fidélité gagne `description` (motif d'une
transaction `RETURN`, avec les points non retirés faute de solde).

## Batch

Job `RETURNS_UPDATE_JOB` (`ReturnsUpdateJobImp`, ShedLock `returnsUpdateJob`, toutes les 10 min,
actif partout car les transporteurs sont simulés), une transaction par retour à chaque étape :

1. `ReceiveApprovedReturnsTasklet` : `APPROVED` depuis plus de `cybertech.returns.transit-delay`
   (1 h) → `RECEIVED` (`receivedAt`).
2. `AutoInspectReturnsTasklet` : inspection simulée (voir plus haut), sautée si désactivée.
3. `RetryReturnRefundsTasklet` : reprises des remboursements.

## Propriétés

Valeurs par défaut dans le code (`@Value`), rien à ajouter à `application.properties` :

```properties
cybertech.returns.window=14d
cybertech.returns.transit-delay=1h
cybertech.returns.job.activated=true
cybertech.returns.job.cron=0 */10 * * * *
cybertech.returns.auto-inspection.enabled=true    # false dans application-prod.properties
cybertech.returns.inspection-delay=10m
cybertech.returns.refund-retry-delay=5m
cybertech.returns.refund-max-attempts=5
cybertech.returns.refund-confirmation-delay=1h
```

Dans `application.properties` : `cybertech.admin.alert.recipients=${ADMIN_ALERT_RECIPIENTS:admin@cybertech.local}`.

## Données

- `ReturnRequestEntity` (`returnRequestTable`) et `ReturnItemEntity` (`returnItemTable`),
  `@Version` hérité de `BaseEntity` (les décisions admin concurrentes donnent un 409
  `CONCURRENT_MODIFICATION`).
- Clés étrangères en `ON DELETE CASCADE` (`@OnDelete`) : supprimer une commande livrée (possible
  côté admin) ou un utilisateur supprime ses retours.
- Session 2 : colonnes `inspectedAt`, `acceptedAt`, `refusalReason`, `totalReturn`,
  `refundAmount`, `refundShippingAmount`, `vatBreakdown` (JSON), `refundRequestedAt`,
  `refundAttempts`, `refundLastError`, `refundedAt` sur `returnRequestTable` ; `restocked` sur
  `returnItemTable` ; `returnedAmount` sur `orderTable` ; `description` et `returnRequestId`
  (unique, `ON DELETE SET NULL`) sur `loyaltyTransactionTable` (type `RETURN`) ; enum
  `notificationType` de `notificationTable` complété des 4 types de retour.
- Migrations à passer avant le déploiement (`ddl-auto=validate`), idempotentes :
  `sql/migrations/2026-11-28-returns.sql` puis `sql/migrations/2026-11-30-returns-settlement.sql`.

## Session 3 (reste à faire)

- Bon d'achat au lieu d'un remboursement : **retenu le 2026-12-17, au choix du client**
  (remboursement par défaut, bon d'achat s'il le demande à la création du retour). Conçu avec les
  avoirs comptables dans `docs/superpowers/specs/2026-12-17-vat-invoices-credit-notes-design.md`
  (lot C) ; pas encore implémenté.
- Collection Postman du circuit complet : **faite le 2026-12-17** (dossier `Returns`).
- Prompt front : **fait le 2026-12-22** (`docs/front/prompt-retours-bon-achat-factures.md`).
- Suivi admin des remboursements abandonnés : **fait le 2026-12-22** (voir « Suivi admin des
  remboursements en échec »).
- Alerte admin et `refund.failed` : **faits le 2026-12-22** (voir « Remboursement refusé par la
  banque » et « Alertes admin »).

## À faire côté front

- Bouton « Retourner des articles » sur une commande `DELIVERED` de moins de 14 jours : choix des
  lignes et quantités (reste disponible = quantité commandée − retours non refusés), motif,
  commentaire ; `POST /returns`.
- Page « Mes retours » (`GET /returns/mine`) et détail (`GET /returns/{uuid}`) : statut, numéro
  de suivi, motif du refus, montant remboursé (`refundAmount`, dont port), articles remis en
  stock, dates d'inspection et de remboursement.
- Commande : afficher `returnedAmount` ; statut `RETURNED`.
- Historique fidélité : afficher `description` des transactions `RETURN`.
- Back-office : liste filtrable, boutons « Accepter » / « Refuser » (motif obligatoire) sur un
  retour `REQUESTED`, et « Inspection : valider / refuser (motif) » sur un retour `RECEIVED`.
- Back-office : page « Remboursements en échec » (`GET /admin/returns/refund-failures`), boutons
  « Relancer » et « Marquer remboursé à la main » (note obligatoire). Un `refundLastError`
  commençant par `Refund failed at the bank` signale un `refund.failed` (carte refusée).
- Suivi client : un retour remboursé peut redevenir `ACCEPTED` (`refundedAt` nul) après un
  `refund.failed` ; afficher « Remboursement en cours de régularisation ».
- Détail complet : `docs/front/prompt-retours-bon-achat-factures.md`.
- `npm run gen:api`.
