# Spec — TVA 2/2 : factures, avoirs, HT/TVA dans les e-mails, bon d'achat au retour

> Date : 2026-12-17 · Statut : **validé par le propriétaire le 2026-12-17** (réponses en §10)
> Prérequis livrés : TVA 1/2 (`docs/vat.md`, 2026-11-28), retours 1/3 et 2/3 (`docs/returns.md`).
> Hors périmètre : OSS / ventes hors France, export comptable (FEC), facturation électronique
> B2B (réforme 2026-2027 : ne concerne pas les ventes aux particuliers), clients professionnels.

## 1. Contexte

La TVA est calculée et **figée** sur la commande (`orderTable.totalExclTax`, `totalVat`,
`vatBreakdown`, `orderItemTable.vatRate`) et sur le retour accepté
(`returnRequestTable.vatBreakdown`, déjà annoncé comme « futur avoir »). Il manque :

1. la **facture** : document numéroté, non modifiable, en PDF ;
2. la **facture d'avoir** (document comptable qui annule tout ou partie d'une facture) quand un
   retour est accepté ;
3. le **HT / la TVA dans les e-mails** ;
4. la décision du 2026-12-17 sur les retours : **le client choisit** entre le remboursement
   (par défaut) et un **bon d'achat**.

Attention au vocabulaire : en français, « avoir » désigne deux choses différentes.
Ce document dit **avoir** pour le document comptable (facture d'avoir) et **bon d'achat** pour
le crédit utilisable sur une prochaine commande. Un bon d'achat produit lui aussi un avoir : la
vente est annulée dans les deux cas, seul le mode de restitution change.

## 2. Ce que le code permet déjà (lu le 2026-12-17)

| Point | État |
|---|---|
| Montants HT / TVA par taux d'une commande | figés, `VatBreakdownLine` |
| Montants HT / TVA d'un retour accepté | figés (`ReturnRequestEntity.vatBreakdown`, `refundAmount`, `refundShippingAmount`) |
| Montant remboursé **par ligne** d'un retour | calculé dans `ReturnRefundCalculationUtils` mais **pas exposé ni stocké** (seulement le total `productsAmount`) |
| Désignation du produit sur la ligne | **non figée** : `OrderItemEntity` pointe vers `ProductEntity` (le nom peut changer) |
| Adresse de facturation | aucune ; `UserEntity.address` (modifiable) et `OrderEntity.shippingAddress` (figée) |
| Identité du vendeur (raison sociale, SIREN, n° TVA) | **absente** de la config |
| Bibliothèque PDF | **aucune** (Thymeleaf présent pour les e-mails) |
| Pièce jointe e-mail | `MailServiceImp` crée déjà un `MimeMessageHelper` multipart, sans pièce jointe |
| Stockage S3 | `S3Service.uploadFile(MultipartFile, folder)` seulement : il faut un envoi de `byte[]` et une lecture |

Où une commande peut encore changer de montant (vérifié) :

- `updateOrder` et `cancelOrder` : seulement **avant** `SHIPPED` ;
- `charge.refunded` hors retour (passage à `REFUNDED`) : commandes pas encore expédiées ;
- après expédition : **uniquement par les retours** (`OrderPaymentConfirmationTransactionalDelegateImp`,
  commentaire « A delivered order can only be refunded through its returns »).

D'où la décision D1.

## 3. Décisions proposées (à valider)

**D1 — La facture est émise à l'expédition (`SHIPPED`)**, dans la transaction de
`ShipOrderTransactionalDelegate.claimAndShip`. Pour une vente de biens, la TVA devient exigible
à la livraison, et à ce stade le montant ne bouge plus que par un retour. Conséquence : une
commande annulée ou modifiée avant expédition n'a jamais de facture, donc jamais besoin d'un avoir
pour ces cas. *Alternative écartée : facture au paiement (`PAID`), qui obligerait à émettre un
avoir puis une nouvelle facture à chaque `updateOrder` ou `cancelOrder` payé.*

**D2 — Numérotation continue, sans trou, une série par type et par an** :
`FA-2026-000001` (factures), `AV-2026-000001` (avoirs). Compteur en base
(`documentSequenceTable (series, year, nextValue)`) lu avec `SELECT … FOR UPDATE` **dans la même
transaction** que le document : un rollback rend le numéro, donc pas de trou (un
`AUTO_INCREMENT` MySQL en laisserait). Le verrou sérialise les émissions d'une même série :
acceptable au volume du projet.

> **Remplacé (décision du propriétaire, 2026-12-17, lot B)** : numéro = préfixe, année, id en base sur
> 6 chiffres (`FA-2026-000042`), via `DocumentNumberUtils` ; plus de compteur verrouillé. Unique et
> croissant, trous acceptés (pas de prod réelle). Voir §10 point 6.

**D3 — L'avoir est émis à l'acceptation du retour (`ACCEPTED`)**, dans la transaction de
`ReturnSettlementTransactionalDelegate`, pas au remboursement : la décision commerciale est prise
là, le remboursement Stripe peut être réessayé plus tard. Un avoir reprend les lignes retournées
(montant après leur part de remise), la ligne de port si le retour est total, le `vatBreakdown`
du retour, et cite obligatoirement le numéro de la facture d'origine.

**D4 — Le document est figé en base, le PDF est rendu une seule fois et stocké.**
Les entités `InvoiceEntity` / `CreditNoteEntity` portent tout le contenu (instantané du vendeur,
de l'acheteur, des lignes avec désignation, des totaux). Le PDF est généré **après commit**
(listener `AFTER_COMMIT`, pattern du projet), déposé sur S3 sous
`invoices/2026/FA-2026-000001.pdf`, avec sa clé et son empreinte SHA-256 en base. S'il manque
(échec de génération ou de S3), un job de rattrapage `INVOICE_PDF_JOB` le refait. Le
téléchargement lit le PDF stocké, il ne le recalcule jamais (un changement de gabarit ne doit pas
modifier une facture déjà émise ; conservation 10 ans).

**D5 — Bibliothèque PDF : openhtmltopdf (fork maintenu `io.github.openhtmltopdf`,
PDFBox, licence LGPL)** avec un gabarit Thymeleaf `templates/pdf/invoice.html`, réutilisant le
moteur déjà configuré. Police embarquée (DejaVu Sans ou équivalent) pour `€` et les accents.
*Écartés : iText (AGPL), JasperReports (lourd). Risque : compatibilité Java 26 preview, à vérifier
par un essai avant tout le reste (étape 0 du lot A).*

**D6 — Commandes expédiées avant la fonctionnalité** : pas de rattrapage massif. Si un retour est
accepté sur une commande sans facture, la facture est émise à ce moment-là (datée du jour,
mention « facture établie a posteriori »), puis l'avoir. Il n'y a pas et n'y aura pas de prod
réelle (confirmé le 2026-12-17) : seules les données de test locales sont concernées.

**D7 — E-mails : HT et TVA affichés, pas de PDF en pièce jointe dans la v1.**
Le PDF est généré après commit, en même temps que l'e-mail d'expédition : le joindre créerait une
course. L'e-mail d'expédition dit « votre facture FA-… est disponible dans votre espace client »
(lien front). Pièce jointe possible plus tard, voir « Évolution : PDF joint » ci-dessous.

*Évolution : PDF joint (non prévue en v1).* `MailServiceImp` construit déjà un
`MimeMessageHelper(message, true, "UTF-8")` multipart : il suffit d'ajouter à `EmailDto` une
liste de pièces jointes **par référence** (`{fileName, s3Key, contentType}`) et d'appeler
`helper.addAttachment(fileName, new ByteArrayResource(s3Service.download(key)), contentType)`.
On stocke la clé S3, jamais les octets, parce que la ligne `notificationTable.payload` est
rejouée par `REDELIVER_FAILED_NOTIFICATIONS_JOB`. L'envoi part d'un e-mail « Votre facture
FA-… » publié par le listener du PDF après son dépôt sur S3 : plus de course avec la génération.
Sans dépendance nouvelle (Mailpit affiche les pièces jointes en local).

**D8 — Bon d'achat au retour (lot C)** : voir §7. Le choix se fait **à la demande de retour**,
remboursement par défaut.

## 4. Lot A — Factures

### Données

`InvoiceEntity extends BaseEntity` → `invoiceTable` :

| Colonne | Rôle |
|---|---|
| `number` (unique) | `FA-2026-000001` |
| `issuedAt` | date d'émission (= expédition) |
| `orderId` (unique, FK) | une facture par commande |
| `sellerSnapshot` (JSON) | raison sociale, adresse, SIREN, RCS, n° TVA intracommunautaire, capital |
| `buyerName`, `buyerAddress` (JSON) | nom + adresse **de livraison** de la commande (pas d'adresse de facturation distincte dans le modèle) |
| `lines` (JSON) | désignation figée, quantité, prix unitaire TTC, taux, HT, TVA, TTC par ligne + ligne de port |
| `discountLabel`, `discountAmount` | remise ou récompense fidélité, telle qu'appliquée |
| `totalExclTax`, `totalVat`, `totalInclTax`, `vatBreakdown` (JSON) | copiés de la commande, jamais recalculés |
| `paymentSummary` | « Payée par carte le … » (date `paidAt`) |
| `pdfKey`, `pdfSha256`, `pdfGeneratedAt` | nulls tant que le PDF n'existe pas |
| `lateIssue` (bool) | D6 |

`documentSequenceTable (series VARCHAR, year INT, nextValue BIGINT, PK(series, year))`.

Identité du vendeur : propriétés `cybertech.invoice.seller.*` (valeurs fictives en dev,
variables d'environnement / Secret en déploiement), copiées dans `sellerSnapshot` à chaque
émission. Démarrage refusé en profil `prod` si une valeur obligatoire manque.

### Mentions obligatoires sur le PDF (vente à un particulier)

Numéro et date ; identité, adresse, SIREN, n° TVA du vendeur ; nom et adresse de l'acheteur ;
date de la vente (date de commande) ; pour chaque ligne : désignation, quantité, prix unitaire
HT, taux de TVA ; remise ; total HT, TVA par taux, total TTC ; date et mode de paiement (déjà
payé). Pour un avoir : en plus, le numéro de la facture d'origine.

### Code (suivant les conventions)

- `DocumentNumberService` / `Imp` : `nextNumber(series)` sous verrou (`@Transactional(MANDATORY)`).
- `InvoiceService` / `Imp` : `issueForOrder(order)` appelé par `claimAndShip`, idempotent (contrainte
  unique `orderId`) ; publie `InvoiceIssuedEvent`.
- `InvoicePdfRenderer` (Thymeleaf → openhtmltopdf), `InvoicePdfListener` (`AFTER_COMMIT`) qui
  rend, envoie sur S3, enregistre clé + empreinte.
- `S3Service` : ajout de `upload(byte[], key, contentType)` et `download(key)`.
- `InvoicePdfRecoveryTasklet` + job `INVOICE_PDF_JOB` (toutes les 5 min, factures sans `pdfKey`).
- `OrderItemEntity.productName` (nouvelle colonne, figée à la création et à `updateOrder`) pour
  que la désignation ne dépende plus du catalogue ; rétro-remplie par la migration.

### API

| Méthode | Chemin | Rôle |
|---|---|---|
| `GET` | `/api/v1/services/invoices/mine` | factures et avoirs de l'appelant, paginés (type, numéro, date, TTC, commande) |
| `GET` | `/api/v1/services/invoices/{uuid}/pdf` | PDF (propriétaire ou ADMIN) ; 404 inconnu ou d'un autre ; 409 `INVOICE_PDF_NOT_READY` tant que le PDF n'est pas généré |
| `GET` | `/api/v1/services/admin/invoices?from&to&type` | liste admin (contrôle, futur export) |

`OrderResponseDto` gagne `invoiceUuid`, `invoiceNumber` (null avant expédition).
Nouvelles exceptions `InvoiceNotFoundException`, `InvoicePdfNotReadyException`, mappées dans
`ErrorManagementController`. `*ApiSpec` pour l'OpenAPI.

## 5. Lot B — Avoirs (retours acceptés)

- `CreditNoteEntity` → `creditNoteTable` : mêmes colonnes que la facture + `invoiceId` (FK),
  `returnRequestId` (unique), `refundMethod` (`CARD` ou `STORE_CREDIT`, lot C).
- `ReturnRefundCalculationUtils` renvoie aussi le **détail par ligne** (montant TTC après part de
  remise, HT, TVA), dont la somme égale exactement `productsAmount` (même règle d'arrondi que
  `VatCalculationUtils` : le dernier élément prend le reste).
- Émis dans `ReturnSettlementTransactionalDelegate` à l'acceptation (D3) ; facture émise d'abord
  si absente (D6). PDF : même chaîne que le lot A (gabarit `templates/pdf/credit-note.html`).
- `ReturnRequestResponseDto` gagne `creditNoteUuid`, `creditNoteNumber`. Le PDF se télécharge par
  le même endpoint (`/invoices/{uuid}/pdf` sert les deux types ; ou `/credit-notes/{uuid}/pdf`,
  à trancher à l'implémentation selon la lisibilité de l'OpenAPI).

### HT / TVA dans les e-mails (lots A et B)

| Gabarit | Ajout |
|---|---|
| `order-confirmation`, `payment-confirmation`, `order-update` | « Total HT », « TVA » (détail par taux si plusieurs taux), « Total TTC » |
| `shipping-confirmation` | mêmes montants + numéro de facture + lien vers l'espace client |
| `return-refunded` | montant remboursé HT / TVA (du `vatBreakdown` du retour) + numéro d'avoir |

Les montants viennent des colonnes figées, jamais d'un recalcul. Commande ancienne sans TVA
figée : lignes HT/TVA masquées (`th:if`).

## 6. Schéma

Pas de script de migration : il n'y aura pas de prod (décision du 2026-12-17), le schéma local
évolue par `ddl-auto=update`. Les nouvelles tables (`documentSequenceTable`, `invoiceTable`,
`creditNoteTable`) et la colonne `orderItemTable.productName` sont seulement ajoutées à
`sql/databaseSchemaInitFile.sql` pour qu'une base neuve soit complète. Les lignes de commande
existantes ont `productName` null : la facture retombe alors sur le nom actuel du produit.

## 7. Lot C — Bon d'achat à la place du remboursement (décision du 2026-12-17)

Règle du propriétaire : **le client choisit**. Bon d'achat s'il le demande, remboursement sinon.

- **Où se fait le choix** : champ `refundMethod` (`CARD` par défaut, `STORE_CREDIT`) dans
  `POST /returns`. Pour une rétractation, la loi impose de rembourser par le même moyen de
  paiement sauf accord exprès du client : le choix explicite dans le formulaire vaut accord
  (case à cocher côté front, texte à valider).
- **À l'acceptation** : même calcul, même avoir comptable ; au lieu de la demande de
  remboursement Stripe, le montant crédite le solde de bon d'achat du client et le retour passe
  directement `REFUNDED` (méthode `STORE_CREDIT`, pas d'attente de `charge.refunded`).
- **Données** : `storeCreditTable` (mouvements : crédit d'un retour, utilisation sur une commande,
  restitution, expiration), solde = somme des mouvements, comme la fidélité.
- **Utilisation** : au devis et à la commande, `useStoreCredit: true` consomme le solde jusqu'au
  total. Fiscalement, un bon utilisable sur des produits à taux différents est un **bon à usages
  multiples** : c'est un **moyen de paiement**, il ne réduit **pas** la base de TVA (contrairement à
  une remise). La facture montre le TTC complet puis « payé par bon d'achat : x € ».
  Conséquence technique : le montant débité par Stripe devient `totalAmount − bon d'achat` ;
  si le bon couvre tout, pas de PaymentIntent et la commande passe `PAID` directement. C'est la
  partie la plus délicate (paiement, outbox, annulation, `updateOrder`).
- **Annulation / modification / retour** d'une commande payée en partie par bon d'achat :
  la part bon d'achat est rendue au solde, la part carte remboursée sur la carte.
- **Validité proposée** : 12 mois, cumulable avec une campagne ou une récompense (c'est un
  paiement, pas une remise).

Le lot C dépend du lot B (avoir) et touche le paiement : il mérite sa propre session et une
relecture de cette section avant de commencer.

> **Avancement (2026-12-17)** : lot C découpé en deux. **C1 fait** (gagner : `refundMethod`, crédit à
> l'acceptation, retour `REFUNDED` aussitôt, `storeCreditTable`, expiration, `GET /store-credit/me[/history]`,
> `docs/store-credit.md`). **C2 à faire** : utilisation au devis / à la commande / au paiement.
>
> **Avancement (2026-12-22)** : **C2 fait** (`useStoreCredit` au devis et à la commande, lots verrouillés,
> Stripe débite le reste, bon couvrant tout → `PAID` sans PaymentIntent, bon rendu à l'annulation /
> annulation automatique / suppression / remboursement total, `updateOrder` : baisse remboursée d'abord
> sur la carte puis rendue au bon, facture « Payé par bon d'achat »). **C2b à faire** : retour d'une
> commande payée en partie par bon (partage carte / bon du remboursement).
>
> **Avancement (2026-12-22, suite)** : **C2b fait** : le retour est plafonné à ce qui reste payé carte + bon ;
> part carte d'abord, le reste rendu au bon à l'acceptation (lots d'origine, `storeCreditRestoredAmount`) ;
> part carte nulle → `REFUNDED` aussitôt sans Stripe ; retour en bon : seule la part carte devient un
> nouveau lot ; e-mail avec le partage. Le lot C est terminé.

## 8. Tests

- `DocumentNumberServiceImpTest` + IT de concurrence : 20 émissions parallèles → numéros 1 à 20,
  aucun trou, aucun doublon ; rollback → numéro réutilisé.
- `InvoiceServiceImpTest` : instantané complet, idempotence, montants égaux à la commande.
- Rendu PDF : extraction du texte par PDFBox, présence des mentions obligatoires, `€` et accents.
- `ReturnRefundCalculationUtilsTest` : somme des lignes = `productsAmount` (cas de remise, 100 %,
  plusieurs taux).
- IT : `InvoiceFlowIT` (commande → expédition → facture → PDF → téléchargement, accès d'un autre
  utilisateur 404), extension de `ReturnFlowIT` (avoir à l'acceptation, référence de facture).
- Gabarits e-mail : variables HT/TVA présentes, masquées sur commande ancienne.
- Lot C : tests dédiés du paiement mixte, bon couvrant tout, annulation, expiration.

## 9. Découpage en sessions

| Session | Contenu | Pré-requis |
|---|---|---|
| A | Étape 0 : essai openhtmltopdf sur Java 26 ; numérotation ; facture à l'expédition ; PDF + S3 + job de rattrapage ; endpoints ; `productName` figé ; e-mails commande/expédition | aucun (décisions validées, identité vendeur fictive inventée) |
| B | Détail par ligne des retours ; avoir à l'acceptation ; PDF avoir ; e-mail de remboursement ; `ReturnFlowIT` | A |
| C | Bon d'achat (choix au retour, solde, utilisation au paiement) | B + relecture du §7 |

## 10. Décisions du propriétaire

Réponses du propriétaire (2026-12-17) :

1. D1, facture à l'expédition : **oui**.
2. Prod réelle : **non, et il n'y en aura pas** ; émission tardive au besoin, pas de script de
   migration (§6).
3. Identité vendeur : **valeurs fictives inventées**.
4. D7, pas de PDF joint en v1 : **oui** (évolution décrite sous D7).
5. Lot C, choix à la demande de retour, validité 12 mois, cumulable : **oui**.
6. D2 (lot B) : compteur sans trou jugé surdimensionné pour un projet portfolio : **numéro simple tiré
   de l'id** (`FA-<année>-<id>`, `AV-<année>-<id>`), `documentSequenceTable` supprimée.
