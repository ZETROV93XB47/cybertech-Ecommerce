# Factures et avoirs

Livré le 2026-12-17 (TVA 2/2, lots A et B). Spec : `docs/superpowers/specs/2026-12-17-vat-invoices-credit-notes-design.md`.
Hors périmètre : bon d'achat au retour (lot C), PDF joint aux e-mails (évolution D7 de la spec).

## Règles

- **Émission à l'expédition.** La facture est émise dans la transaction qui passe la commande à
  `SHIPPED` (`ShipOrderTransactionalDelegate.claimAndShip`, appelé par `SHIP_ALL_PAID_ORDERS_JOB`).
  Une commande n'a qu'une facture (`invoiceTable.orderId` unique, `issueForOrder` idempotent).
- **Numérotation simple** (décision du propriétaire, 2026-12-17) : préfixe, année d'émission, id
  en base sur 6 chiffres : `FA-2026-000042` (facture), `AV-2026-000007` (avoir)
  (`DocumentNumberUtils`). Unique et croissant, mais pas continu : un rollback ou l'autre type de
  document laisse un trou, ce qui ne compterait qu'en vraie prod (il n'y en a pas). Le document est
  inséré avec un numéro provisoire unique (UUID sans tirets), puis son vrai numéro, tiré de l'id
  `IDENTITY`, est posé dans la même transaction. Le compteur verrouillé
  du lot A (`documentSequenceTable`) a été retiré.
- **Facture figée.** Tout est copié depuis la commande au moment de l'émission, rien n'est
  recalculé : vendeur (`cybertech.invoice.seller.*`, fictif), acheteur (nom du compte + adresse de
  livraison), lignes (désignation = `orderItemTable.productName` figé à la commande, quantité,
  PU HT/TTC, taux, totaux), livraison en ligne à part au taux principal, remise (libellé + montant
  TTC), TVA par taux (`orderTable.vatBreakdown`), totaux, date de paiement, part payée par bon
  d'achat (`paidByStoreCredit`, lot C2 : la TVA reste celle du total, la facture imprime « Payé par
  bon d'achat : x € » puis la part carte). Une commande antérieure
  à la TVA sans `vatBreakdown` voit sa ventilation recalculée depuis ses lignes à l'émission.
- **Lien commande → facture dénormalisé** : `orderTable.invoiceUuid` / `invoiceNumber`, exposés dans
  `OrderResponseDto` (pas de `@OneToOne` inverse).

## Avoirs (lot B)

- **Émis à l'acceptation d'un retour** (`ReturnSettlementTransactionalDelegateImp.accept`, même
  transaction ; inspection admin ou automatique), pas au remboursement Stripe. Un avoir par retour
  (`creditNoteTable.returnRequestId` unique, `issueForReturn` idempotent).
- **Contenu figé** : chaque ligne retournée à son montant remboursé (après sa part de remise,
  `ReturnRefund.lines()` de `ReturnRefundCalculationUtils`, dont la somme vaut exactement la part
  produits ; si le remboursement est plafonné, réparti au prorata, la dernière ligne prend le
  reste), puis la livraison remboursée (retour total) au taux principal ; TVA = `vatBreakdown`
  figé sur le retour ; total TTC = `refundAmount`. L'avoir cite le numéro de la facture corrigée
  et reprend son acheteur.
- **Commande sans facture** (expédiée avant le lot A) : la facture est émise d'abord, datée du jour,
  mention « Facture établie a posteriori » (`lateIssue`), puis l'avoir.
- `returnRequestTable.creditNoteUuid` / `creditNoteNumber`, exposés dans `ReturnRequestResponseDto`.
- Facture et avoir partagent leurs colonnes (`BillingDocumentEntity`, `@MappedSuperclass`) et toute
  la chaîne PDF.

## PDF

- Rendu HTML → PDF : templates Thymeleaf `templates/pdf/invoice.html` et `credit-note.html` + openhtmltopdf 1.2.2
  (PDFBox), polices DejaVu Sans embarquées (`resources/fonts/`) pour les accents et le `€`.
- Rendu **après commit** (`InvoicePdfListener`, `InvoiceIssuedEvent`, AFTER_COMMIT) : un échec
  (S3 indisponible…) n'annule jamais l'expédition, il est journalisé.
- Stockage : bucket **privé** `cybertech-invoices` (créé au premier dépôt, jamais le bucket public
  des images produit), clé `invoices/<année>/<numéro>.pdf`, SHA-256 conservé sur la facture.
- Rattrapage : `INVOICE_PDF_JOB` (cron `0 */5 * * * *`, ShedLock) rend les factures et avoirs sans PDF émis
  depuis plus de `pdf-retry-delay` (2 min), par pages de `batch-size` (50).

## API

| Méthode | Chemin | Rôle | Réponse |
|---|---|---|---|
| GET | `/api/v1/services/invoices/mine` | USER, ADMIN | page de mes factures (défaut 20, `issuedAt` desc) |
| GET | `/api/v1/services/invoices/{uuid}/pdf` | client de la facture, ADMIN | `application/pdf`, pièce jointe `<numéro>.pdf` |
| GET | `/api/v1/services/admin/invoices?from&to` | ADMIN | factures émises entre deux dates ISO incluses |
| GET | `/api/v1/services/credit-notes/mine` | USER, ADMIN | page de mes avoirs (défaut 20, `issuedAt` desc) |
| GET | `/api/v1/services/credit-notes/{uuid}/pdf` | client du retour, ADMIN | `application/pdf`, pièce jointe `<numéro>.pdf` |

Erreurs : `404 INVOICE_NOT_FOUND` / `CREDIT_NOTE_NOT_FOUND` (inconnu **ou** document d'un autre
client, pour ne pas révéler son existence), `409 INVOICE_PDF_NOT_READY` (PDF pas encore rendu,
réessayer ; même code pour les avoirs).

## E-mails

Bloc HT / TVA (fragment `templates/email/fragments/vat.html`, variables posées par
`NotificationVatUtils`) dans `order-confirmation`, `order-update`, `payment-confirmation` et
`shipping-confirmation` : total HT, puis TVA (une ligne par taux s'il y en a plusieurs). Le bloc est
masqué pour une commande sans TVA figée. L'e-mail d'expédition affiche aussi le total TTC et le
numéro de facture, lu après le commit de l'expédition. L'e-mail `return-refunded` affiche le HT / la
TVA remboursés (TVA figée du retour) et le numéro d'avoir.

## Configuration

```properties
cybertech.invoice.bucket=cybertech-invoices
cybertech.invoice.key-prefix=invoices
cybertech.invoice.pdf-retry-delay=2m
cybertech.invoice.pdf-job.activated=true      # false en profil test
cybertech.invoice.pdf-job.cron=0 */5 * * * *
cybertech.invoice.pdf-job.batch-size=50
cybertech.invoice.seller.*                    # identité légale imprimée (fictive)
```

## Schéma

Pas de script de migration (pas de prod) : `ddl-auto=update` en local, et
`sql/databaseSchemaInitFile.sql` complété (`invoiceTable`, `creditNoteTable`,
`orderItemTable.productName`, `orderTable.invoiceUuid` / `invoiceNumber`,
`returnRequestTable.creditNoteUuid` / `creditNoteNumber`). En base locale existante, la table
`documentSequenceTable` du lot A reste, inutilisée (`ddl-auto=update` ne supprime rien) : on peut
la supprimer à la main (`DROP TABLE documentSequenceTable`). La colonne JSON des lignes
s'appelle `invoiceLines` : `lines` est un mot réservé MySQL.
