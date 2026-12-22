# TVA

Livré le 2026-11-28 (session 1 sur 2 : calcul, TVA figée sur la commande, exposition dans l'API).
Hors périmètre de cette session : factures / PDF, avoirs, montants HT / TVA dans les emails, OSS
européen.

## Règles (choix du propriétaire)

1. **Les prix restent TTC.** `ProductEntity.price`, le `unitPrice` des lignes, le total
   (`totalAmount` / `finalAmount`) et les frais de port incluent la TVA. Rien de ce que paie le
   client ne change : on déduit seulement le HT et la TVA de ces montants.
2. **Un taux par catégorie de produit** : `productCategorySchemaTable.vatRate` (pourcentage, 0 à
   100, 2 décimales), 20,00 par défaut et pour toutes les catégories actuelles.
3. **TVA calculée sur ce qui est réellement payé** : après la remise de campagne ou la récompense
   fidélité, qui réduisent la base taxable.
   - Les frais de port sont taxés au taux du **groupe principal** : le groupe de taux dont le
     montant TTC des produits est le plus élevé (à égalité, le taux le plus haut).
   - Avec plusieurs taux, la remise est répartie entre les groupes au prorata de leur montant TTC
     produits. Calcul dans l'ordre des groupes du plus petit au plus grand : chaque part est
     `arrondi(remise restante × groupe / montant restant, 2, HALF_UP)`, et le dernier groupe (le
     principal) prend le reste. Les centimes tombent donc juste et aucun groupe ne passe sous zéro.
4. **Par groupe de taux** : `amountInclTax` (TTC), `taxableAmount` (HT) =
   `arrondi(TTC / (1 + taux / 100), 2, HALF_UP)`, `vatAmount` = TTC − HT. Un groupe sans montant
   (remise à 100 %) n'apparaît pas.
   Totaux de la commande : `totalExclTax` = Σ HT, `totalVat` = Σ TVA, et Σ TTC = `totalAmount`
   exactement (vérifié par les tests, y compris remise à 100 %, port offert et montant nul).
5. **Figée sur la commande** (un taux peut changer ensuite) :
   - `orderItemTable.vatRate` : taux de chaque ligne ;
   - `orderTable.totalExclTax`, `orderTable.totalVat` et `orderTable.vatBreakdown` (JSON :
     `[{rate, taxableAmount, vatAmount, amountInclTax}]`, taux le plus haut d'abord).
   Colonnes nullables pour les commandes anciennes (toutes rétro-remplies par la migration).
6. **Modification d'une commande** (`updateOrder`), même règle que le prix
   (`OrderPricingUtils.unitPricesForUpdate`) : une ligne qui garde son prix d'origine (quantité
   inchangée ou en baisse) garde son taux figé ; une ligne repassée au prix du jour (quantité en
   hausse) ou ajoutée prend le taux actuel de sa catégorie. Les totaux et le détail sont recalculés.

Exemple : 100,00 € à 20 % + 50,00 € à 5,5 %, remise 10,00 €, port 5,00 €. Part de remise du
groupe 5,5 % : 10 × 50 / 150 = 3,33 → 46,67 € TTC (44,24 HT + 2,43 TVA). Groupe 20 % : 100 − 6,67
+ 5 = 98,33 € TTC (81,94 HT + 16,39 TVA). Total 145,00 € = 126,18 HT + 18,82 TVA.

## Code

| Élément | Rôle |
|---|---|
| `VatCalculationUtils.compute` | Calcul pur (groupes, répartition de la remise, port, arrondis). |
| `VatRateService` / `VatRateServiceImp` | Taux actuel par catégorie (une requête, sans cache : un changement de taux vaut pour la commande suivante). Catégorie inconnue : 20 % et un WARN. |
| `OrderPriceCalculationServiceImp` | Ajoute `totalExclTax`, `totalVat`, `vatBreakdown` à `PriceCalculationResultDto`. |
| `OrderPricingUtils` | `cartPriceRequest` (taux du jour), `vatRatesForUpdate` (règle 6), `applyPriceBreakdown` (copie sur la commande). |
| `VatBreakdownLine` | Ligne du détail, stockée en JSON ; normalise les montants à 2 décimales (MySQL relit `20.00` en `20.0`). |

Le devis (`POST /order/quote`), la commande passée et la commande modifiée passent par le même
calcul : la TVA du devis est celle de la commande passée juste après.

## API

- `OrderResponseDto` : `totalExclTax`, `totalVat`, `vatBreakdown` (null sur une commande
  antérieure non rétro-remplie) ; `orderItems[].vatRate`.
- `OrderQuoteResponseDto` : `totalExclTax`, `totalVat`, `vatBreakdown`.
- Catégories (admin) : `vatRate` dans la réponse ; facultatif à la création (20,00 si absent) et
  à la modification (`PATCH`) ; hors de [0, 100] ou plus de 2 décimales → 400. Un nouveau taux vaut
  pour les commandes passées ensuite.

## Migration

`src/main/resources/sql/migrations/2026-11-28-vat.sql` (idempotente) : ajoute les colonnes si
elles manquent (`vatRate DECIMAL(5,2) NOT NULL DEFAULT 20.00` sur les catégories : sans défaut,
MySQL remplirait 0, soit aucune TVA), puis rétro-remplit les lignes et commandes à 20 %, frais de
port compris, à partir de `totalAmount`. À passer en prod avant le déploiement
(`ddl-auto=validate`). Appliquée en local le 2026-11-28 (sauvegarde préalable des trois tables).

## Pour la suite (session 2 et au-delà)

- Factures : faites le 2026-12-17 (`docs/invoices.md`), elles copient `vatBreakdown` et
  `orderItems[].vatRate` figés. Avoirs : livrés au lot B (`docs/invoices.md`), TVA du retour reprise telle quelle.
- Emails : `totalExclTax` / `totalVat` affichés depuis le 2026-12-17 (`docs/invoices.md`, § E-mails).
- Ventes hors France / OSS : le taux dépendrait aussi du pays de livraison (non géré).
