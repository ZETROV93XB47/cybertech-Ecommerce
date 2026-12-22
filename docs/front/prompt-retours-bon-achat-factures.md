# Prompt front : retours produit, bon d'achat, factures et avoirs

> À coller dans la session Claude Code du **repo front** (Next.js). Écrit le 2026-12-22 à partir du
> backend (`develop_back`). Sources détaillées côté backend : `docs/returns.md`, `docs/store-credit.md`,
> `docs/invoices.md`, collection Postman `docs/postman/Cybertech-API.postman_collection.json`
> (dossiers Returns, Invoices, Credit notes, Store credit, Order).

## Mission

Ajoute au front le parcours **retour produit** (client et back-office), le **bon d'achat** (le
gagner sur un retour, le dépenser au paiement) et l'accès aux **factures et avoirs PDF**.
Avant de coder :

1. Lance `npm run gen:api` pour régénérer le client à partir de l'OpenAPI du backend. N'écris
   aucun type à la main pour ces endpoints.
2. Lis les conventions du repo front (structure, client HTTP, gestion des erreurs, i18n, tests) et
   suis-les.
3. Propose un plan découpé en lots, un lot = une PR, puis attends mon accord.

Règles :
- **N'invente rien.** Un champ ou un comportement absent de l'OpenAPI ou de ce document →
  `⚠️ À CONFIRMER` et question à la fin.
- Affiche les libellés envoyés par le backend (`statusLabel`, `reasonLabel`, `typeLabel`) au lieu
  de traduire les enums toi-même.
- Montants : `BigDecimal` en JSON (nombre), en euros, deux décimales, format français.
- Erreurs : le backend renvoie `ErrorResponseDto` avec `errorCode`. Chaque `errorCode` listé
  ci-dessous a son message utilisateur.
- Tous les appels passent par l'API versionnée (`/api/v1/services/...`, en-tête
  `X-API-VERSION: 1.0`, JWT Keycloak), comme le reste du front.

---

## Lot 1 : demander un retour (client)

**Où** : détail d'une commande. Le bouton « Retourner des articles » n'apparaît que si
`status = DELIVERED` et que la livraison date de 14 jours au plus (`deliveredAt`). Le backend
revérifie tout.

**Formulaire** (`POST /api/v1/services/returns`, corps `ReturnRequestCreateDto`) :
- `orderUuid` ;
- `items[]` : `orderItemUuid` (= `orderItems[].uuid` de la commande) et `quantity` > 0. Au moins
  une ligne. Le reste retournable d'une ligne = quantité commandée − unités déjà dans des retours
  non `REJECTED`. Calcule-le avec `GET /returns/mine` filtré sur la commande, sinon laisse le
  backend répondre 409 ;
- `reason` : `WITHDRAWAL` (Droit de rétractation), `DEFECTIVE`, `WRONG_ITEM`,
  `DAMAGED_IN_TRANSIT` ;
- `comment` : facultatif, 1 000 caractères au plus ;
- `refundMethod` : `CARD` (défaut) ou `STORE_CREDIT`. Choix « Rembourser sur ma carte » ou
  « Recevoir un bon d'achat (valable 12 mois) ». **Pour une rétractation, choisir le bon d'achat
  exige une case à cocher d'accord exprès** (« J'accepte d'être remboursé en bon d'achat plutôt
  que sur mon moyen de paiement »). Le bouton reste désactivé tant qu'elle n'est pas cochée.

**Après l'envoi** : une rétractation est `APPROVED` tout de suite, avec un numéro de suivi
(`trackingNumber`, `carrier`). Montre-le et dis au client d'envoyer le colis. Les autres motifs
restent `REQUESTED` en attendant la décision d'un admin.

**Erreurs** :

| HTTP | `errorCode` | Message proposé |
|---|---|---|
| 400 | `INVALID_REQUEST` | Formulaire invalide (champ en erreur) |
| 400 | `RETURN_ITEM_NOT_IN_ORDER` | Cet article ne fait pas partie de la commande |
| 403 | `ORDER_DOESNT_BELONGS_TO_USER` | Commande introuvable |
| 404 | `ORDER_NOT_FOUND` | Commande introuvable |
| 409 | `ORDER_NOT_RETURNABLE` | Cette commande ne peut pas être retournée |
| 409 | `RETURN_WINDOW_EXPIRED` | Le délai de retour de 14 jours est dépassé |
| 409 | `RETURN_QUANTITY_EXCEEDED` | Quantité trop élevée (le message donne le reste disponible) |

## Lot 2 : suivre ses retours (client)

- **« Mes retours »** : `GET /returns/mine` (paginé, plus récents d'abord).
- **Détail** : `GET /returns/{uuid}` (404 `RETURN_REQUEST_NOT_FOUND` si ce n'est pas le sien).
- **Frise des statuts** (`status`, libellé `statusLabel`) :
  `REQUESTED` → `APPROVED` → `RECEIVED` → `ACCEPTED` → `REFUNDED`, avec les branches `REJECTED`
  (motif `rejectionReason`) et `REFUSED_AFTER_INSPECTION` (motif `refusalReason`). Dates :
  `requestedAt`, `approvedAt`, `rejectedAt`, `receivedAt`, `inspectedAt`, `acceptedAt`,
  `refundedAt`.
- **Articles** : `items[]` (`productName`, `quantity`, `unitPrice`, `restocked`).
- **Remboursement** (dès `ACCEPTED`) :
  - `refundAmount` TTC, dont `refundShippingAmount` (port, seulement sur un retour total,
    `totalReturn = true`) ;
  - TVA : `vatBreakdown[]` (taux, HT, TVA, TTC) ;
  - moyen : `refundMethod` (`CARD` ou `STORE_CREDIT`) ;
  - **commande payée en partie par bon d'achat** : si `storeCreditRestoredAmount > 0`, affiche
    « dont x € rendus à votre bon d'achat (date de validité d'origine) » et le reste « remboursé
    sur votre carte » (ou « crédité sur votre bon d'achat » pour `STORE_CREDIT`) ;
  - `ACCEPTED` en carte : « Remboursement en cours ». `REFUNDED` : « Remboursé le … ».
  - un retour `REFUNDED` peut redevenir `ACCEPTED` (`refundedAt` nul) si la banque refuse le
    remboursement après coup (le client reçoit un e-mail « Le remboursement de votre retour n'a
    pas abouti ») : garde le libellé « Remboursement en cours », sans message d'erreur technique.
  - `refundedManually = true` : remboursé par le service client, hors carte. Libellé neutre
    « Remboursé par notre service client ».
- **Avoir** : `creditNoteNumber`, et lien PDF `GET /credit-notes/{creditNoteUuid}/pdf` quand il
  est présent.
- **Commande** : afficher `returnedAmount` et le statut `RETURNED` (tout a été retourné).

## Lot 3 : bon d'achat (client)

- **« Mon bon d'achat »** (espace client) : `GET /store-credit/me` → `balance`, `currency`,
  `nextExpiringAmount`, `nextExpiryAt` (zéros / null sans bon). Afficher « x € expirent le … ».
- **Historique** : `GET /store-credit/me/history` (paginé, plus récents d'abord) : `typeLabel`,
  `amount` (négatif pour `USE` / `EXPIRE`), `occurredAt`, `expiresAt` et `remainingAmount` (lots
  `CREDIT`), `description`, liens vers le retour (`returnUuid`) ou la commande (`orderUuid`).
- **Au paiement** (page de validation de commande) :
  - case « Utiliser mon bon d'achat (solde : x €) », visible si `storeCreditBalance > 0` dans la
    réponse du devis ;
  - devis `POST /management/order/quote` avec `useStoreCredit` : la réponse donne
    `storeCreditApplied` et `amountToPay` (ce que la carte paiera). Affiche les deux ;
  - commande `POST /management/order/place` avec le même `useStoreCredit` ;
  - le bon est un **moyen de paiement, pas une remise** : total, HT et TVA restent ceux de la
    commande. Ne le montre pas comme une réduction ;
  - bon couvrant tout (`amountToPay = 0`) : la commande revient `PAID` directement, sans paiement
    par carte. Affiche la confirmation sans attendre Stripe. Une carte enregistrée reste exigée
    par le backend (validateur inchangé) ;
  - détail de commande : `storeCreditAmount` (payé par bon) et `cardAmount` (payé par carte).

## Lot 4 : factures et avoirs (client)

- **« Mes factures »** : `GET /invoices/mine` → `number`, `issuedAt`, `orderUuid`,
  `totalExclTax`, `totalVat`, `totalInclTax`, `vatBreakdown`, `paidByStoreCredit`,
  `pdfAvailable`. PDF : `GET /invoices/{uuid}/pdf` (`application/pdf`, téléchargement).
- Sur la commande : `invoiceUuid` / `invoiceNumber` (null avant l'expédition) → lien PDF.
- **« Mes avoirs »** : `GET /credit-notes/mine` → `number`, `issuedAt`, `invoiceNumber`,
  `returnUuid`, `orderUuid`, totaux, `vatBreakdown`, `pdfAvailable`. PDF :
  `GET /credit-notes/{uuid}/pdf`.
- Le PDF n'est accessible qu'à son propriétaire (404 sinon). Télécharge-le avec le JWT (fetch +
  blob), pas par un lien `<a href>` nu.

## Lot 5 : back-office des retours (ADMIN)

- **Liste** : `GET /admin/returns?status=...` (statut répétable, paginé, plus récents d'abord),
  filtres par statut.
- **Décision** sur un retour `REQUESTED` :
  - `POST /admin/returns/{uuid}/approve` ;
  - `POST /admin/returns/{uuid}/reject` avec `{"reason": "..."}` (obligatoire, 500 caractères au plus).
- **Inspection** d'un retour `RECEIVED` : `POST /admin/returns/{uuid}/inspect` avec
  `{"decision": "ACCEPT"}` ou `{"decision": "REFUSE", "refusalReason": "..."}`.
  - Montre le montant calculé renvoyé (`refundAmount`, `storeCreditRestoredAmount`).
  - En local, une inspection simulée tourne seule au bout de 10 minutes : un 409
    `CONCURRENT_MODIFICATION` veut dire qu'elle est passée avant l'admin. Recharge la ligne.
- **Remboursements en échec** (nouvelle page) : `GET /admin/returns/refund-failures` (paginé,
  plus anciens d'abord) :
  - colonnes `returnUuid`, `orderUuid`, `customerEmail`, `refundAmount`,
    `outstandingCardRefund`, `refundAttempts` / `maxAttempts`, `refundLastError`, `acceptedAt` ;
  - badge « Abandonné » si `abandoned = true` ; badge « Refusé par la banque » si
    `refundLastError` commence par `Refund failed at the bank` (carte du client fermée ou expirée :
    la relance n'a de sens qu'avec une carte valable, sinon rembourser autrement) ;
  - action « Relancer » : `POST /admin/returns/{uuid}/retry-refund`. La réponse dit si Stripe a
    accepté (`refundRequestedAt` renseigné) ou si l'échec continue ;
  - action « Marquer remboursé à la main » : modale avec une note obligatoire (1 à 500
    caractères, ex. référence de virement) → `POST /admin/returns/{uuid}/refunded-manually` avec
    `{"note": "..."}`. Le retour passe `REFUNDED` et disparaît de la liste ;
  - 409 `INVALID_RETURN_STATUS_TRANSITION` pour ces deux actions : le retour n'est plus en
    attente de remboursement. Recharge la liste.
- **Factures (admin)** : `GET /admin/invoices?from=AAAA-MM-JJ&to=AAAA-MM-JJ` (paginé).

## Tests attendus côté front

- Formulaire de retour : la case d'accord bloque `STORE_CREDIT` + `WITHDRAWAL` ; reste
  retournable ; chaque `errorCode` du lot 1 affiche son message.
- Détail de retour : chaque statut, partage bon / carte, `refundedManually`.
- Paiement : `useStoreCredit` envoyé au devis et à la commande ; affichage de `amountToPay` ;
  commande `PAID` sans Stripe quand le bon couvre tout.
- Téléchargement PDF avec le JWT.
- Back-office : relance et règlement manuel (note obligatoire), gestion du 409.

## Questions à me poser à la fin

Liste ce qui reste `⚠️ À CONFIRMER`, et les écarts entre ce document et l'OpenAPI généré.
