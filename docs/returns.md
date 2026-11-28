# Retours produit

Session 1 sur 3, livrée le 2026-11-28 : demande de retour, décision admin, transit simulé,
réception. L'inspection, le remboursement et le reste arrivent aux sessions 2 et 3 (voir la fin).

## Le circuit

```
                 WITHDRAWAL                        batch (1 h)
 commande  ──► REQUESTED ──► APPROVED ─────────────► RECEIVED ──► (session 2)
 DELIVERED        │  admin approve ▲                               ACCEPTED ──► REFUNDED
                  │                                                REFUSED_AFTER_INSPECTION
                  └─ admin reject ─► REJECTED
```

`ReturnStatus` (libellé français exposé dans `statusLabel`) :

| Statut | Libellé | Utilisé |
|---|---|---|
| `REQUESTED` | Demandé | session 1 |
| `APPROVED` | Accepté, en attente du colis | session 1 |
| `REJECTED` | Refusé | session 1 |
| `RECEIVED` | Colis reçu | session 1 |
| `ACCEPTED` | Retour validé | session 2 |
| `REFUSED_AFTER_INSPECTION` | Refusé après inspection | session 2 |
| `REFUNDED` | Remboursé | session 2 |

`ReturnReason` (libellé dans `reasonLabel`) : `WITHDRAWAL` (Droit de rétractation),
`DEFECTIVE` (Produit défectueux), `WRONG_ITEM` (Erreur de produit), `DAMAGED_IN_TRANSIT`
(Endommagé pendant la livraison).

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

La commande elle-même ne change pas dans cette session (pas de `RETURNED`, pas de remboursement).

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

`ReturnRequestResponseDto` : `uuid`, `orderUuid`, `status` + `statusLabel`, `reason` +
`reasonLabel`, `comment`, `items[]` (`orderItemUuid`, `productUuid`, `productName`, `quantity`,
`unitPrice` payé TTC), `trackingNumber`, `carrier`, `requestedAt`, `approvedAt`, `rejectedAt`,
`rejectionReason`, `receivedAt` (champs absents à `null`).

## Transit simulé

Job `RETURNS_UPDATE_JOB` (`ReturnsUpdateJobImp`, ShedLock `returnsUpdateJob`, toutes les 10 min
comme le job des commandes, actif partout car les transporteurs sont simulés) : étape
`ReceiveApprovedReturnsTasklet`. Un retour `APPROVED` depuis plus de
`cybertech.returns.transit-delay` (1 h) passe `RECEIVED` avec `receivedAt`, une transaction par
retour (`ReceiveReturnTransactionalDelegate`, `REQUIRES_NEW`) : un échec ou un conflit
optimiste ne bloque pas les autres, le retour est repris au passage suivant. Délai réel : 1 h à
1 h 10 après l'approbation.

## Propriétés

Valeurs par défaut dans le code (`@Value`), rien à ajouter à `application.properties` :

```properties
cybertech.returns.window=14d
cybertech.returns.transit-delay=1h
cybertech.returns.job.activated=true
cybertech.returns.job.cron=0 */10 * * * *
```

## Données

- `ReturnRequestEntity` (`returnRequestTable`) et `ReturnItemEntity` (`returnItemTable`),
  `@Version` hérité de `BaseEntity` (les décisions admin concurrentes donnent un 409
  `CONCURRENT_MODIFICATION`).
- Clés étrangères en `ON DELETE CASCADE` (`@OnDelete`) : supprimer une commande livrée (possible
  côté admin) ou un utilisateur supprime ses retours.
- Migration à passer avant le déploiement (`ddl-auto=validate`) :
  `src/main/resources/sql/migrations/2026-11-28-returns.sql` (nouvelles tables seulement,
  idempotente). Appliquée en local le 2026-11-28 ; schéma validé contre les entités.

## Sessions suivantes

- **Session 2** : inspection admin (`RECEIVED → ACCEPTED | REFUSED_AFTER_INSPECTION`),
  remboursement Stripe partiel ou total (`ACCEPTED → REFUNDED`), remise en stock, retrait des
  points de fidélité gagnés (solde négatif accepté), rendu de l'utilisation de remise, statut de
  commande `RETURNED` / `REFUNDED`.
- **Session 3** : notifications (email / Web Push à chaque étape), avoir, collection Postman,
  prompt front.

## À faire côté front

- Bouton « Retourner des articles » sur une commande `DELIVERED` de moins de 14 jours : choix des
  lignes et quantités (reste disponible = quantité commandée − retours non refusés), motif,
  commentaire ; `POST /returns`.
- Page « Mes retours » (`GET /returns/mine`) et détail (`GET /returns/{uuid}`) : statut, numéro
  de suivi, motif du refus.
- Back-office : liste filtrable, boutons « Accepter » / « Refuser » (motif obligatoire).
- `npm run gen:api`.
