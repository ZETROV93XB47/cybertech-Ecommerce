# Factures

Livré le 2026-12-17 (TVA 2/2, lot A). Spec : `docs/superpowers/specs/2026-12-17-vat-invoices-credit-notes-design.md`.
Hors périmètre de ce lot : avoirs et bons d'achat (lot B), PDF joint aux e-mails (évolution D7 de la spec).

## Règles

- **Émission à l'expédition.** La facture est émise dans la transaction qui passe la commande à
  `SHIPPED` (`ShipOrderTransactionalDelegate.claimAndShip`, appelé par `SHIP_ALL_PAID_ORDERS_JOB`).
  Une commande n'a qu'une facture (`invoiceTable.orderId` unique, `issueForOrder` idempotent).
- **Numérotation continue**, sans trou, par série et par année : `FA-2026-000001`, `FA-2026-000002`…
  (`AV-` réservé aux avoirs du lot B). Compteur `documentSequenceTable` (une ligne par clé
  `FA-2026`), verrouillé `SELECT … FOR UPDATE` dans la transaction d'émission : un rollback rend le
  numéro. La ligne d'une nouvelle année est créée dans sa propre transaction (`persist`, jamais
  `save`/merge) **avant** tout verrou : un `FOR UPDATE` sur une clé absente pose un verrou de trou
  InnoDB sur lequel l'insertion attendrait (bug trouvé par `InvoiceFlowIT`).
- **Facture figée.** Tout est copié depuis la commande au moment de l'émission, rien n'est
  recalculé : vendeur (`cybertech.invoice.seller.*`, fictif), acheteur (nom du compte + adresse de
  livraison), lignes (désignation = `orderItemTable.productName` figé à la commande, quantité,
  PU HT/TTC, taux, totaux), livraison en ligne à part au taux principal, remise (libellé + montant
  TTC), TVA par taux (`orderTable.vatBreakdown`), totaux, date de paiement. Une commande antérieure
  à la TVA sans `vatBreakdown` voit sa ventilation recalculée depuis ses lignes à l'émission.
- **Lien commande → facture dénormalisé** : `orderTable.invoiceUuid` / `invoiceNumber`, exposés dans
  `OrderResponseDto` (pas de `@OneToOne` inverse).

## PDF

- Rendu HTML → PDF : template Thymeleaf `templates/pdf/invoice.html` + openhtmltopdf 1.2.2
  (PDFBox), polices DejaVu Sans embarquées (`resources/fonts/`) pour les accents et le `€`.
- Rendu **après commit** (`InvoicePdfListener`, `InvoiceIssuedEvent`, AFTER_COMMIT) : un échec
  (S3 indisponible…) n'annule jamais l'expédition, il est journalisé.
- Stockage : bucket **privé** `cybertech-invoices` (créé au premier dépôt, jamais le bucket public
  des images produit), clé `invoices/<année>/<numéro>.pdf`, SHA-256 conservé sur la facture.
- Rattrapage : `INVOICE_PDF_JOB` (cron `0 */5 * * * *`, ShedLock) rend les factures sans PDF émises
  depuis plus de `pdf-retry-delay` (2 min), par pages de `batch-size` (50).

## API

| Méthode | Chemin | Rôle | Réponse |
|---|---|---|---|
| GET | `/api/v1/services/invoices/mine` | USER, ADMIN | page de mes factures (défaut 20, `issuedAt` desc) |
| GET | `/api/v1/services/invoices/{uuid}/pdf` | client de la facture, ADMIN | `application/pdf`, pièce jointe `<numéro>.pdf` |
| GET | `/api/v1/services/admin/invoices?from&to` | ADMIN | factures émises entre deux dates ISO incluses |

Erreurs : `404 INVOICE_NOT_FOUND` (inconnue **ou** facture d'un autre client, pour ne pas révéler
son existence), `409 INVOICE_PDF_NOT_READY` (PDF pas encore rendu, réessayer).

## E-mails

Bloc HT / TVA (fragment `templates/email/fragments/vat.html`, variables posées par
`NotificationVatUtils`) dans `order-confirmation`, `order-update`, `payment-confirmation` et
`shipping-confirmation` : total HT, puis TVA (une ligne par taux s'il y en a plusieurs). Le bloc est
masqué pour une commande sans TVA figée. L'e-mail d'expédition affiche aussi le total TTC et le
numéro de facture, lu après le commit de l'expédition.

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
`sql/databaseSchemaInitFile.sql` complété (`invoiceTable`, `documentSequenceTable`,
`orderItemTable.productName`, `orderTable.invoiceUuid` / `invoiceNumber`). La colonne JSON des lignes
s'appelle `invoiceLines` : `lines` est un mot réservé MySQL.
