# Plan

- [x] **Session du 2026-12-22 (nuit) — `refund.failed` + alertes admin** (estimé ~1 h 30). `mvnw test` 3 439 / 0 échec / 17 ignorés ; `ReturnFlowIT` 16/16 (+1), `OrderFlowIT` 21/21, `PaymentWebhookFlowIT` 16/16.
  - [x] Webhook `refund.failed` (`StripeEventType.REFUND_FAILED`) → `RefundFailureService(Imp)` : ligne REFUND `FAILED` (commande verrouillée), retour rouvert ou alerte « commande ».
  - [x] `ReturnRefundTransactionalDelegate.reopenFailedRefundWithinTransaction` : retour `ACCEPTED` à redemander (même s'il était `REFUNDED` : `returnedAmount` repris, commande `DELIVERED` si total), tentatives au maximum, `refundGeneration` + 1.
  - [x] Clés d'idempotence par série (`return-<uuid>[-<paymentId>]-r<n>`, `ReturnRefundUtils.idempotencyKey(..., generation)`, `returnUuidOf`) ; `paymentTable.idempotencyKey` en 80 ; `returnRequestTable.refundGeneration` (schéma).
  - [x] Alertes admin : `AdminAlertType`, `AdminAlertDto`, `AdminAlertEvent`, `AdminAlertListener` (AFTER_COMMIT), `AdminAlertService(Imp)`, `email/admin-alert.html`, `cybertech.admin.alert.recipients` ; alerte à l'abandon (`countFailure`, une fois par série).
  - [x] Client : `RETURN_REFUND_FAILED` (type, sujet, gabarit `return-refund-failed.html`, `ReturnRefundFailedNotification`, e-mail/SMS + Web Push).
  - [x] Tests : delegate (+9), `RefundFailureServiceImpTest` (+9, nouveau), `AdminAlertServiceImpTest` (+4, nouveau), webhook (+2), utils (+2), gabarits (+3, nouveau), notifications (+3), enums (4 mis à jour), `ReturnFlowIT` (+1).
  - [x] Docs : `docs/returns.md` (« Remboursement refusé par la banque », « Alertes admin », notifications, propriétés), prompt front, Postman (description du webhook), progress.md.

- [x] **Session du 2026-12-22 (fin) — Retours 3/3 : suivi admin des remboursements en échec + prompt front** (estimé ~1 h 30). `mvnw test` 3 398 / 0 échec / 17 ignorés ; `ReturnFlowIT` 15/15.
  - [x] `returnRequestTable.manualRefundNote`, `ReturnRequestResponseDto.refundedManually` ; `ReturnRequestRepository.findRefundFailures` ; `ReturnRefundUtils.markRefundedClosingTotal` (commun règlement / webhook / manuel).
  - [x] `ReturnRefundTransactionalDelegate` : `resetAttemptsWithinTransaction`, `markRefundedManuallyWithinTransaction` (commande puis retour verrouillés) ; tests.
  - [x] `ReturnRefundAdminService` (liste, relance, règlement manuel), `ReturnRequestService.getForAdmin` ; tests.
  - [x] `ReturnRequestAdminController` + ApiSpec : `GET /refund-failures`, `POST /{uuid}/retry-refund`, `POST /{uuid}/refunded-manually` ; tests `@WebMvcTest`.
  - [x] IT `ReturnFlowIT.abandonedRefundIsFollowedUpByAnAdmin` (a trouvé une `LazyInitializationException` à la relecture, corrigée).
  - [x] Prompt front `docs/front/prompt-retours-bon-achat-factures.md`, `docs/returns.md`, Postman (3 requêtes), schéma, `progress.md`, commit.

- [x] **Session du 2026-12-22 (suite) — TVA 2/2, lot C2b : retour d'une commande payée en partie par bon d'achat** (estimé ~1 h 30). `mvnw test` 3 375 / 0 échec / 17 ignorés ; `ReturnFlowIT` 14/14, `OrderFlowIT` 21/21, `InvoiceFlowIT` 3/3.
  - [x] `returnRequestTable.storeCreditRestoredAmount` (entité, DTO, schéma) ; `ReturnRefundUtils.cardPartOf` / `storeCreditRestoredOf`, `outstandingRefund` sur la part carte ; tests.
  - [x] Règlement : plafond = reste payé carte + bon, part carte d'abord, reste rendu au bon (`restoreForOrder`) à l'acceptation ; part carte nulle → `REFUNDED` aussitôt ; retour en bon : seule la part carte devient un nouveau lot ; tests.
  - [x] Stripe (`ReturnRefundTransactionalDelegateImp`) : ne rembourse que la part carte ; tests.
  - [x] E-mail `return-refunded` : part rendue au bon / part carte (événement, payload, notification, template) ; tests.
  - [x] 2 ITs `ReturnFlowIT`, `mvnw test` vert, docs, Postman, schéma, `progress.md`, commit.

- [x] **Session du 2026-12-22 — TVA 2/2, lot C2 : utiliser le bon d'achat au paiement** (estimé ~2 h ; les retours d'une commande payée en partie par bon = lot C2b, session suivante). `mvnw test` 3 360 / 0 échec / 17 ignorés ; `OrderFlowIT` 21/21, `ReturnFlowIT` 12/12, `InvoiceFlowIT` 3/3.
  - [x] `StoreCreditTransactionType` `USE` / `RESTORE`, lien `orderId` sur `storeCreditTable`, `orderTable.storeCreditAmount` ; `StoreCreditService` : solde utilisable, dépense sur une commande (lots verrouillés, ceux qui expirent d'abord), restitution partielle ou totale (idempotente) ; tests.
  - [x] Devis : `useStoreCredit` → `storeCreditBalance`, `storeCreditApplied`, `amountToPay` ; tests.
  - [x] Commande : dépense à la création, Stripe débite `total − bon` ; bon couvrant tout → `PAID` sans PaymentIntent (même transition que le webhook) ; `retryPayment` sur la part carte ; tests.
  - [x] Restitution : annulation, annulation automatique (job), suppression, remboursement total (webhook) ; `updateOrder` : payé = carte + bon, baisse remboursée d'abord sur la carte puis rendue au bon ; tests.
  - [x] Facture : « Payé par bon d'achat : x € » (instantané + PDF + DTO) ; tests.
  - [x] IT bout en bout, `mvnw test` vert, docs, Postman, schéma, `progress.md`, commit.

- [x] **Session du 2026-12-17 (soir) — TVA 2/2, lot C1 : gagner un bon d'achat au retour** (estimé ~2 h ; l'utilisation du bon au paiement = lot C2, session suivante). `mvnw test` 3 331 / 0 échec / 17 ignorés ; `ReturnFlowIT` 12/12, `InvoiceFlowIT` 3/3.
  - [x] `RefundMethod` (`CARD` défaut, `STORE_CREDIT`) sur `ReturnRequestCreateDto` / `ReturnRequestEntity` / `ReturnRequestResponseDto` ; tests.
  - [x] `StoreCreditTransactionEntity` (`storeCreditTable` : CREDIT / EXPIRE, lots avec reste et expiration 12 mois), repository, `StoreCreditService(Imp)` (crédit d'un retour idempotent, solde, historique, expiration d'un lot) ; tests.
  - [x] Acceptation d'un retour `STORE_CREDIT` : avoir, crédit du solde, retour `REFUNDED` aussitôt (montant rendu sur la commande, commande `RETURNED` sur retour total, `ReturnRefundedEvent`), pas de remboursement Stripe ; montant restant payé des retours suivants corrigé ; tests.
  - [x] Job `STORE_CREDIT_EXPIRATION_JOB` (quotidien, ShedLock) ; tests.
  - [x] API `GET /store-credit/me`, `GET /store-credit/me/history` (`*ApiSpec`) ; tests MockMvc.
  - [x] E-mail `return-refunded` : « crédité sur votre bon d'achat » ; tests.
  - [x] `ReturnFlowIT` (retour en bon d'achat), `mvnw test` vert, docs (`docs/returns.md`, `docs/store-credit.md`), Postman, schéma, `progress.md`, commit.

- [x] **Session du 2026-12-17 (suite) — numérotation simplifiée + TVA 2/2, lot B : avoirs** (estimé ~2 h). `mvnw test` 3 302 / 0 échec / 17 ignorés ; `ReturnFlowIT` 11/11, `InvoiceFlowIT` 3/3, `ShipPaidOrdersStepIT` 5/5. Numéro inséré provisoire (UUID) puis remplacé par `FA/AV-<année>-<id>` dans la même transaction.
  - [x] Numérotation simplifiée (décision du propriétaire) : numéro = préfixe + année + id du document (`FA-2026-000042`), plus de `documentSequenceTable` ni de `DocumentNumberService` ; tests, docs, spec.
  - [x] `ReturnRefundCalculationUtils` : détail par ligne retournée (TTC après part de remise), somme = `productsAmount` ; tests.
  - [x] Colonnes communes facture / avoir dans une classe mère ; `CreditNoteEntity` (facture d'origine, retour, lignes, TVA du retour) ; `CreditNoteService.issueForReturn` à l'acceptation (`ReturnSettlementTransactionalDelegateImp`), facture émise d'abord si absente (« établie a posteriori ») ; `ReturnRequestEntity.creditNoteUuid/Number` ; tests.
  - [x] PDF avoir (`templates/pdf/credit-note.html`), rendu après commit, rattrapage par `INVOICE_PDF_JOB` ; tests.
  - [x] API : `GET /credit-notes/mine`, `GET /credit-notes/{uuid}/pdf` ; `ReturnRequestResponseDto.creditNoteUuid/creditNoteNumber` ; tests MockMvc.
  - [x] E-mail `return-refunded` : HT / TVA remboursés + numéro d'avoir ; tests.
  - [x] `ReturnFlowIT` (avoir à l'acceptation, référence de la facture) ; `mvnw test` vert ; docs, Postman, `progress.md`, commit.

- [x] **Session du 2026-12-17 — TVA 2/2, lot A : factures** (spec `docs/superpowers/specs/2026-12-17-vat-invoices-credit-notes-design.md`, estimé ~2 h ; e-mails HT/TVA faits aussi). `mvnw test` 3 272 / 0 échec / 17 ignorés ; `InvoiceFlowIT` 3/3, `ShipPaidOrdersStepIT` 5/5. Bug trouvé par l'IT : verrou de trou InnoDB sur la création du compteur de l'année (corrigé) ; colonne `lines` réservée en MySQL → `invoiceLines`.
  - [x] Étape 0 : openhtmltopdf sur Java 26 (dépendance, rendu d'un PDF de test avec `€` et accents).
  - [x] Identité vendeur fictive (`cybertech.invoice.seller.*`, `@ConfigurationProperties`) ; numérotation `DocumentSequenceEntity` + `DocumentNumberService` (verrou, sans trou) + tests.
  - [x] `OrderItemEntity.productName` figé à la création / `updateOrder`.
  - [x] `InvoiceEntity` + `InvoiceService.issueForOrder` dans `ShipOrderTransactionalDelegate.claimAndShip` (idempotent) + `InvoiceIssuedEvent` + tests.
  - [x] PDF : gabarit Thymeleaf `templates/pdf/invoice.html`, `InvoicePdfRenderer`, `S3Service` upload/download d'octets, listener AFTER_COMMIT, job de rattrapage `INVOICE_PDF_JOB` + tests.
  - [x] API : `GET /invoices/mine`, `GET /invoices/{uuid}/pdf`, `GET /admin/invoices` ; `OrderResponseDto.invoiceUuid/invoiceNumber` ; exceptions + `ErrorManagementController` ; `*ApiSpec` ; tests MockMvc.
  - [x] E-mails : HT / TVA dans confirmation, paiement, modification ; numéro de facture dans l'e-mail d'expédition.
  - [x] `InvoiceFlowIT` ; `mvnw test` vert ; docs (`docs/invoices.md`), Postman, `progress.md`, commit.

- [x] **Session du 2026-11-30 — Outbox Stripe, retours 2/3** (estimé ~2 h).
  - [x] **Outbox Stripe** (`mvnw test` vert, `PaymentWebhookFlowIT` 16/16, démarrage `ddl-auto=validate` OK, migration `2026-11-30-payment-outbox.sql` passée en local ; 4 commandes locales bloquées remises en PAID par le rattrapage) : webhook `payment_intent.succeeded` / `payment_failed` / `charge.refunded` → ligne d'outbox écrite dans la même transaction que le statut du paiement ; job (ShedLock) qui applique les lignes en attente (commande PAID / stock libéré / remboursement) ; les listeners AFTER_COMMIT ne sont plus le seul chemin ; rattrapage des commandes déjà bloquées (paiement SUCCESS, commande pas PAID) ; vérifier que le nettoyage des réservations de stock ne libère pas le stock d'une commande payée ; tests + `PaymentWebhookFlowIT`.
  - [x] **Retours, session 2 sur 3** (`mvnw verify` avec seuil JaCoCo : 3 156 tests / 0 échec / 17 ignorés ; `ReturnFlowIT` 11/11, `PaymentWebhookFlowIT` 16/16, `LoyaltyFlowIT` 5/5, `OrderFlowIT` 19/19 ; migration `2026-11-30-returns-settlement.sql` passée en local) : inspection admin (`RECEIVED` → `ACCEPTED` / `REFUSED_AFTER_INSPECTION`), remboursement Stripe au prorata (remise/récompense, livraison si retour total), retrait des points gagnés, libération de l'usage de remise sur retour total, remise en stock, statut commande `RETURNED`/`REFUNDED`, notifications e-mail + push ; tests + `ReturnFlowIT`.
  - [x] `mvnw test` vert après chaque étape ; `progress.md` ; commits.

- [x] **Session du 2026-11-28 — Docker Compose au démarrage, TVA (1/2), circuit de retour (1/3)** (estimé ~2 h).
  - [x] `spring-boot-docker-compose` : démarre la stack locale au lancement en profil `dev` (`application-dev.properties`, `start-only`), désactivé ailleurs ; MySQL ignoré par la détection (garde `spring.datasource.*`) ; montage du script d'init en chemin relatif. Vérifié : démarrage avec stack déjà lancée.
  - [x] **TVA, session 1 sur 2** (commit `e36610d`, `mvnw test` 2 793 / 0 échec / 17 ignorés, `OrderFlowIT` 19/19, migration passée en local) : taux par catégorie (20 % par défaut), prix catalogue TTC, TVA calculée après remise/récompense, livraison au taux du produit principal, ventilation par taux figée sur la commande ; devis + réponse commande ; migration + backfill ; tests unitaires + `OrderFlowIT`.
  - [x] **Retours, session 1 sur 3** (`ReturnFlowIT` 7/7, migration `2026-11-28-returns.sql` passée en local, doc `docs/returns.md`) : `ReturnRequest` / `ReturnItem`, demande client (≤ 14 j après livraison), rétractation approuvée d'office, autres motifs approuvés/refusés par l'admin, numéro de suivi retour simulé, batch transit → `RECEIVED` ; migration ; tests + `ReturnFlowIT`.
  - [x] `mvnw test` vert après chaque étape ; commit. (`progress.md` SITTREP à compléter en début de session suivante)
  - Suite : TVA 2/2 (factures PDF, avoirs, e-mails HT/TVA) ; retours 2/3 (inspection, remboursement au prorata, fidélité, remise en stock, notifications) ; retours 3/3 (IT complète, Postman, prompt front) ; outbox Stripe.

- [x] **Fidélité, suite : notification « commande livrée », points rendus dans leurs lots d'origine, minimum de GOLD à la modification** (2026-11-19).
  - [x] `OrderDeliveredEvent` publié au passage à `DELIVERED` ; e-mail/SMS (`NotificationListener`) + push par navigateur (`WebPushNotificationListener`), avec les points rendus disponibles ; template `delivery-confirmation.html`.
  - [x] `loyaltyRedemptionLotTable` : lots pris par chaque récompense ; l'annulation rend les points à ces lots (date d'expiration d'origine, rien pour un lot déjà expiré).
  - [x] `updateOrder` d'une commande payée avec une récompense : 409 `LOYALTY_REWARD_MIN_ORDER_NOT_REACHED` sous le minimum du palier, avant tout paiement.
  - [x] Migration `2026-11-19-…sql` (passée en local, corrige aussi l'ENUM `notificationType`) ; tests unitaires + `LoyaltyFlowIT` ; docs ; commit.

- [x] **Points de fidélité — session 1 sur 2 : gagner, afficher, expirer** (2026-11-16, estimé ~2 h). Décisions du propriétaire : 1 point par euro payé sur les produits (après remise, hors port, arrondi inférieur) ; points « EN ATTENTE » tant que la commande n'est pas livrée, « DISPONIBLES » à `DELIVERED` ; une commande passe `SHIPPED` → `DELIVERED` 1 h après `shippedAt` (le délai de grâce de 30 min court avant l'expédition, donc pas de conflit) ; 5 paliers de 500 à 10 000 points, récompense différente par palier ; jamais cumulé avec une campagne de remise ; expiration des points ; historique.
  - [x] Passage `SHIPPED` → `DELIVERED` : étape de batch après l'expédition dans le job des commandes, `deliveredAt` sur la commande, délai réglable (`cybertech.shipping.delivery-delay=1h`).
  - [x] Modèle : `loyaltyAccountTable` (solde, `@Version`), `loyaltyTransactionTable` (EARN / REDEEM / EXPIRE..., lots EARN avec `remainingPoints` + `expiresAt`), `loyaltyTierTable` (5 paliers seedés) ; migration SQL + `databaseSchemaInitFile.sql`.
  - [x] Crédit à la livraison dans la même transaction que `DELIVERED` (une seule fois par commande, contrainte unique) ; points en attente calculés depuis les commandes payées non livrées (une annulation les fait disparaître sans écriture).
  - [x] Expiration des lots (12 mois, job quotidien) ; endpoints `GET /loyalty/me`, `GET /loyalty/me/history`, `GET /loyalty/tiers` (public).
  - [x] Tests unitaires + IT (paiement → en attente → livraison → disponibles → expiration) ; `mvnw test` vert ; OpenAPI, Postman, `progress.md`, commit.
- [x] **Points de fidélité — session 2 sur 2 : utiliser une récompense** (2026-11-16). `loyaltyTierKey` au devis et à la commande (400 si combiné avec une campagne) ; points retirés à la commande (plus anciens d'abord) ; récompense figée sur la commande (remise et livraison offerte), gardée par `updateOrder` ; annulation → points rendus ; IT + docs.
  - [x] `DiscountContext` / `DiscountTermsSnapshot` + livraison offerte ; `OrderEntity.loyaltyTierKey` / `loyaltyPointsSpent` ; migration `2026-11-16-loyalty-rewards.sql` (passée en local).
  - [x] `LoyaltyService` : `resolveReward`, `checkRewardApplicable`, `redeem`, `restoreRedeemedPoints`, `releaseOrder` ; 4 exceptions + `ErrorCode` + handlers.
  - [x] Branchements : création, devis, annulation, remboursement, batch d'annulation, suppression.
  - [x] Tests unitaires + IT `LoyaltyFlowIT` (5/5) ; `mvnw test` vert.
  - [x] OpenAPI, `*ApiSpec`, Postman, `progress.md`, commit.

- [x] **Limite d'utilisation par utilisateur sur les campagnes de remise** (2026-11-16, estimé ~1 h 30). `discount_campaign.maxUsesPerUser` (nullable = illimité). Une utilisation = une commande de l'utilisateur avec cette campagne où la remise a été accordée (`discountAmount > 0`), hors `CANCELED` / `REFUNDED` (une annulation ou un remboursement rend l'utilisation). Contrôle au passage de commande et au devis → 409 `DISCOUNT_USAGE_LIMIT_REACHED`. `updateOrder` ne compte pas une nouvelle utilisation.
  - [x] Entité, DTO admin (create/update/response), `DiscountContext` (exposé par `GET /discounts/active`), migration SQL + `databaseSchemaInitFile.sql`.
  - [x] Requête de comptage `OrderRepository`, `DiscountCampaignService#checkUsageLimit`, exception + `ErrorCode` + handler.
  - [x] Appels dans `OrderCreationTransactionalDelegateImp` et `OrderManagementServiceImp#quote`.
  - [x] Tests unitaires (service, admin, création, devis, controller) ; IT `OrderFlowIT` si possible ; `mvnw test` vert.
  - [x] OpenAPI, Postman, `progress.md`, commit.

- [x] **`updateOrder` : prix d'origine conservé** (2026-11-08, estimé ~1 h). Décision du propriétaire, ligne par ligne : quantité inchangée ou diminuée → prix d'origine (`OrderItemEntity.unitPrice`) ; quantité augmentée → prix du jour sur toute la ligne ; produit ajouté → prix du jour.
  - [x] Règle dans `OrderPricingUtils`, utilisée par le calcul du total et par les nouvelles lignes de `updateOrder`.
  - [x] Tests unitaires (utils + service) ; IT `OrderFlowIT` (prix changé puis simple changement d'adresse → ni débit ni remboursement) ; `mvnw test` vert.
  - [x] Docs (OpenAPI / progress.md), commit.

- [x] **Un seul avis par utilisateur et produit, garanti par la base** (2026-11-08, estimé ~45 min) :
  - [x] `ReviewEntity` : contrainte unique `uk_review_user_product (userId, reviewId)` ; migration SQL + `databaseSchemaInitFile.sql`.
  - [x] `ReviewManagementServiceImp#create` : `saveAndFlush` + `DataIntegrityViolationException` → `ReviewAlreadyExistsException` (409), comme la wishlist.
  - [x] Tests unitaires + IT (deux créations simultanées → un avis, un 409 ; la base refuse un 2e avis) ; `mvnw test` vert ; `ProductSearchSortFlowIT` corrigé (un auteur par avis).

- [x] **Suite IT complète verte** (2026-11-08, estimé ~1 h) : `ProductSearchFlowIT` échoue (« Connection refused » vers un Elasticsearch Testcontainers déjà arrêté) quand toute la suite tourne.
  - [x] Cause : chaque contexte Spring en cache garde ses propres conteneurs ; Elasticsearch sans limite de heap → Docker (10 Go) à court de mémoire, ES des contextes anciens tués (`Exited (137)`), Docker Desktop finit par ne plus répondre.
  - [x] Heap ES des ITs à 512 Mo (`TestcontainersConfiguration`) + `spring.test.context.cache.maxSize=4` pour failsafe (`pom.xml`) ; 130 ITs, 0 échec.
  - [x] `progress.md`, commit.

- [ ] **Alerte de retour en stock** (2026-11-07, plan `docs/plans/back-in-stock-alert.md`). Décisions (propositions du plan) : bouton explicite, email + Web Push, tout le monde prévenu, une alerte = un envoi, expiration 90 jours, 409 si déjà en stock. Session 1 (≈ 2 h) : backend + tests unitaires. Session 2 : IT + vérification Mailpit/navigateur.
  - [x] Étape 0 — `ProductStockUtils` (disponible = stock − réservé) et remplacement des 3 calculs existants.
  - [x] Modèle — `StockAlertEntity`, `StockAlertStatus`, `StockAlertRepository`, migration SQL.
  - [x] API — `StockAlertController` + spec (POST / DELETE / GET mine), exceptions 409 + handlers, `SecurityConfig`.
  - [x] Service — `StockAlertService` (subscribe, unsubscribe, findMine, prepareAlert en REQUIRES_NEW, expiration).
  - [x] Notification — type/sujet/template `stock-alert`, payload, handler, cas push.
  - [x] Job `STOCK_ALERT_JOB` + tasklet.
  - [x] Tests unitaires ; `mvnw test` vert ; docs (`docs/stock-alert.md`, OpenAPI) ; `progress.md` ; commit.
  - [x] **Session 2** — IT `StockAlertFlowIT` (6/6, aussi : produit déjà en stock → 409, alerte annulée jamais envoyée) : produit à 0 → abonnement → l'admin remet du stock → job → 1 email, alerte `NOTIFIED` ; 2e passage → rien ; l'annulation d'une commande qui libère du stock déclenche aussi l'alerte ; abonnement concurrent → 409 (contrainte unique réelle) ; suppression d'un produit avec alertes OK.
  - [x] **Session 2** — Postman : dossier « Stock alerts » (3 requêtes).
  - [ ] **Session 2** — Vérification manuelle Mailpit + push dans un navigateur abonné (à faire par le propriétaire : ni backend ni Mailpit ne tournaient sur le poste, et le push demande un navigateur).

- [ ] **Email quotidien de suggestions produits (Gorse)** (2026-11-07). Décisions du propriétaire : **quotidien**, **tous les utilisateurs actifs** (désinscription dans chaque email), **repli sur les meilleures ventes**, **6 produits**. Session 1 (≈ 2 h) : backend + tests unitaires. Session 2 : IT + vérification Mailpit.
  - [x] `UserEntity.recommendationEmailEnabled` (défaut `true`) + `recommendationEmailUnsubscribeToken` ; migration `sql/migrations/2026-11-07-recommendation-email.sql` + `databaseSchemaInitFile.sql` (colonnes + `recommendationTable`).
  - [x] `PATCH /user/me` + `GET /user/me` exposent `recommendationEmailEnabled` ; `POST /recommendations/unsubscribe/{token}` public ; `RecommendationUnsubscribeTokenNotFoundException` → 404 (ErrorCode, handler, OpenAPI).
  - [x] `RecommendationRepository` (garde « déjà envoyé dans les 20 h », produits envoyés les 7 derniers jours) ; requêtes produits achetés / panier / destinataires.
  - [x] `RecommendationDigestService` : Gorse perso puis meilleures ventes ; exclut rupture, achetés, panier, envoyés récemment ; 6 produits ; lignes écrites avant l'envoi. `GorseItemUtils` partagé avec `RecommendationServiceImp`.
  - [x] `NotificationType/Subject/EmailTemplateType.RECOMMENDATION_DIGEST`, payload, handler, template `recommendation-digest.html`.
  - [x] Job `RECOMMENDATION_DIGEST_JOB` (10 h Paris, désactivé en local, activé en prod, ShedLock) + tasklet paginée, un échec n'arrête pas le lot.
  - [x] Tests unitaires (service, tasklet, job, handler, rendu du template, utils, controller, handler d'erreur, `updateMe`) ; `mvnw test` vert.
  - [x] Docs : `docs/recommendation-events.md`, `openapi.yaml` (à la main), `progress.md`.
  - [x] **Session 2** — IT `RecommendationDigestFlowIT` 3/3 (Testcontainers + faux Gorse `MockRestServiceServer` comme `RecommendationSignalsFlowIT` + capture SMTP) : 1 email pour l'utilisateur inscrit, aucun pour le désinscrit, lignes `recommendationTable`, 2e passage le même jour sans email, désinscription par le token.
  - [ ] **Session 2** — Vérification manuelle (à faire par le propriétaire, Mailpit absent du poste) : `RECOMMENDATION_DIGEST_JOB_ACTIVATED=true` + cron rapproché, email lu dans Mailpit (produits, prix, images RustFS, liens).
  - [x] **Session 2** — Postman : requête de désinscription et champ `recommendationEmailEnabled` sur `/user/me`.

- [x] **Index Elasticsearch produit mis à jour après le commit MySQL** (2026-11-06, estimé ~45 min) :
  - [x] `ProductCatalogChangedEvent` publié par `create` / `createWithImage` / `update` / `deleteByUUID` au lieu d'écrire dans ES dans la transaction.
  - [x] `ProductSearchIndexService.syncFromDatabase(uuid)` (REQUIRES_NEW, lecture seule) : produit présent → indexé, absent → document supprimé.
  - [x] `ProductSearchIndexListener` (AFTER_COMMIT, synchrone) : panne ES loguée en ERROR, la requête réussit.
  - [x] Tests unitaires (service, index service, listener) ; `ProductSearchFlowIT` + `ProductSearchSortFlowIT` ; `mvnw test` vert ; `progress.md`, commit.

- [x] **Statut de commande en français dans les emails** (2026-11-06, estimé ~20 min) :
  - [x] `OrderStatus` : libellé français par valeur (`getLabel()`).
  - [x] `OrderConfirmationNotification` / `OrderUpdateNotification` : passer le libellé au template au lieu de l'enum.
  - [x] Tests (enum : libellé non vide pour chaque valeur ; handlers : libellé dans les variables) ; `mvnw test` vert ; `progress.md`, commit.

- [x] **Bugs simples du backlog** (2026-11-06, estimé ~1 h, sans sous-agent) :
  - [x] Tri du backlog : email en doublon à l'inscription (déjà 409, `ad38902`), handler `ORDER_UPDATE` (existe : `OrderUpdateNotification`), revalidation catégorie produit (déjà faite) → notes périmées retirées de `progress.md`.
  - [x] `pom.xml` : retirer `jib-maven-plugin` des `<dependencies>` (le plugin reste dans `<build>`).
  - [x] Avis en doublon : un seul avis par utilisateur et par produit → `ReviewAlreadyExistsException` 409 `REVIEW_ALREADY_EXISTS` (ErrorCode, handler, OpenAPI, tests).
  - [x] `WishlistManagementApiSpec` : documenter `page` / `size` / `sort` de `/wishlist/my-wishlist`.
  - [x] `mvnw test` vert, `progress.md`, commit.

- [x] **Prompt front 12 — carte : suppression sans effet, 2e ajout en 500, remplacement** (2026-10-20) :
  - [x] `deleteBankCard` (et suppression admin) : dissocier la carte de l'utilisateur pour que la suppression ne soit plus annulée par la cascade.
  - [x] `BankCardAlreadyExistsException` → 409 `BANK_CARD_ALREADY_EXISTS` (ErrorCode, handler, OpenAPI).
  - [x] `PUT /bank-card/replace` : validation puis suppression + ajout dans une seule transaction.
  - [x] Tests unitaires + IT (add → delete → get 404 → add 201 ; add en double 409 ; replace 200 ; replace invalide 400 et ancienne carte conservée) ; `mvnw test` vert (2 344 tests, 0 échec) ; `BankCardFlowIT` 5/5 ; OpenAPI, `progress.md`, commit.
- [x] **Prompt front 12 — carte : suppression sans effet, 2e ajout en 500, remplacement** (2026-10-20) :
  - [x] `deleteBankCard` (et suppression admin) : dissocier la carte de l'utilisateur pour que la suppression ne soit plus annulée par la cascade.
  - [x] `BankCardAlreadyExistsException` → 409 `BANK_CARD_ALREADY_EXISTS` (ErrorCode, handler, OpenAPI).
  - [x] `PUT /bank-card/replace` : validation puis suppression + ajout dans une seule transaction.
  - [x] Tests unitaires + IT (add → delete → get 404 → add 201 ; add en double 409 ; replace 200 ; replace invalide 400 et ancienne carte conservée) ; `mvnw test` vert (2 344 tests, 0 échec) ; `BankCardFlowIT` 5/5 ; OpenAPI, `progress.md`, commit.
- [x] **Prompt front 13 — `GET /review/mine`** (2026-10-20, livré `bddcafd`) :
  - [x] Repository + service + `MyReviewDto` + endpoint paginé (size 10, tri `createdAt,desc`), avis de l'appelant uniquement.
  - [x] OpenAPI, tests (unitaires + IT : seulement mes avis, pagination, tri, 401) ; `mvnw test` vert ; `progress.md`, commit.

- [x] **Prompt front 11 — détail structuré de `NOT_ENOUGH_STOCK`** (2026-10-20, estimé < 2 h, sans sous-agent) :
  - [x] `exceptions` — `StockShortage` (productUuid, requested, available ≥ 0) + `NotEnoughStockException` porteuse d'une liste.
  - [x] `StockServiceImp` — `reserveStock` / `resizeReservation` vérifient toutes les lignes puis lèvent une seule exception listant tous les défauts ; `CartStockValidator` fournit UUID/demandé/disponible.
  - [x] `api/error/model` — `StockShortageDto`, `ErrorDetailsDto`, champ `details` (NON_NULL) dans `ErrorResponseDto` ; `ErrorManagementController` le remplit (409 et errorCode inchangés).
  - [x] OpenAPI — 409 `NOT_ENOUGH_STOCK` avec exemple sur `POST /cart/add`, `PATCH /cart/update/{uuid}`, `POST /order/place`, `/update`, `/retry-payment/{uuid}` ; `docs/openapi/openapi.yaml` régénéré.
  - [x] Tests unitaires (lanceurs, available à 0, handler, MVC) + ITs (panier, place, update, 404 sans details) ; `mvnw test` vert (2 329 tests, 0 échec, 17 ignorés) ; `CartFlowIT` + `OrderFlowIT` : 24/24.
  - [x] `progress.md`, commit.

- [x] **Corriger les identifiants MySQL du backend Minikube** :
  - [x] Configurer l'application avec le compte `rookie` et le même `mysql-secret/user-password` que le conteneur MySQL.
  - [x] Retirer le passage du mot de passe root vers le secret de l'application.
  - [x] Vérifier le rendu Helm et appliquer le correctif ; les nouveaux logs ne montrent plus le refus MySQL.
  - [x] Récupérer le statut Helm après l'interruption de l'attente de readiness, sans supprimer ni modifier les données persistantes.
  - [x] Committer uniquement les changements de cette correction.
- [x] **Débloquer le backend Minikube — Elasticsearch** :
  - [x] Diagnostiquer le démarrage : la claim Elasticsearch de 5 Gi contient un index créé par Elasticsearch 10, illisible par le pod 8.15.3.
  - [x] Confirmer avec le propriétaire la réinitialisation destructive du volume Elasticsearch pour repartir proprement.
  - [x] Aligner la version déclarée du chart avec son image 9.2.5.
  - [x] Claim Elasticsearch déjà recréée lors de la session précédente : le pod 9.2.5 démarre sur un volume vide.
  - [x] MongoDB : données en FCV 6.0 illisibles par 8.2.5 → montée 7.0 → 8.0 → 8.2.5 sans perte (aucune base applicative présente).
  - [x] Keycloak 26 : retirer la politique JS « Default Policy » (et sa permission) du realm, dans les deux copies.
  - [x] Gorse 0.5.11 : Redis passé de 7.2 à 8.10.2 (commandes `FT.*` requises).
  - [x] Appliquer le Helmfile avec les secrets du dev (`minikube-dev-secrets.sh`) : 11 releases `deployed`, backend `UP` (db, mongo, redis, elasticsearch).
  - [x] Corrections révélées au déploiement : Redis lancé en `args` (modules), chart Stripe sans port/sondes, checksum des secrets, `spring.mongodb.uri` sans espaces finaux.
- [ ] **Charts et Skaffold** (2026-10-20) :
  - [x] Épingler les images (`latest` / sans tag) et aligner Compose sur Helm (Keycloak 26.0.4, Redis 8.10.2, Gorse 0.5.11, RustFS 1.0.3, Mailpit v1.31.6, aws-cli 2.38.2).
  - [x] Retirer l'environnement Helmfile `production` sans fichier de valeurs.
  - [x] Configurer Jib (`eclipse-temurin:26-jre`, `--enable-preview`, classe principale) et réécrire `skaffold.yml` pour la seule release `cybertech-app`.
  - [x] `skaffold run` : build Jib OK (~11 s, image dans le Docker de Minikube) ; deploy bloqué sous Windows sans le mode développeur (plugin Helm 4 installé en symlink).
  - [ ] Activer le mode développeur Windows (propriétaire) puis revalider `skaffold run`.
  - [x] Tests Maven, `progress.md`, commit.
- [x] **Supprimer Vault du projet et remplacer son usage par des secrets Kubernetes/env** :
  - [x] Migrer les placeholders secrets de `application-prod.properties` vers des variables d'environnement et retirer la dépendance/configuration Spring Vault.
  - [x] Retirer Vault de Docker Compose et Helm (chart, options du chart applicatif et chart Stripe).
  - [x] Actualiser les consignes locales/Minikube et les commentaires de configuration liés aux secrets.
  - [x] Vérifier le module `com.novatech.cybertech` (`mvn test`: 2 287 tests, 0 échec, 15 ignorés), les 11 charts Helm restants et le rendu Helmfile (45 sources sans Vault).
  - [x] Ne supprimer aucun PVC ; l'ancienne release Vault Minikube a été désinstallée après confirmation du contexte et aucune claim Vault n'existait.
  - [x] Committer uniquement les fichiers de cette tâche, sans embarquer les changements préexistants.
- [x] **Retirer Loki, Grafana et LocalStack de Helm Minikube** (estimation : 15–25 min) :
  - [x] Supprimer les releases Helmfile et leurs charts ; garder Vault désactivé tel quel.
  - [x] Nettoyer les deux runbooks et `progress.md`, inclure les commandes de retrait des anciennes releases et le sort des PVC.
  - [x] Vérifier lint/rendu backend-only et vérifier qu'aucune référence de déploiement active ne reste : 12 charts lintés, 45 sources rendues, sans release/chart retiré.
  - [x] Committer uniquement les fichiers de cette tâche, sans embarquer les changements préexistants.
- [ ] **Retirer le frontend du déploiement Minikube** (estimation : 20–30 min, dans la session de 2 h) :
  - [x] Supprimer `front-app-chart` et sa release/configuration du Helmfile ; garder le backend et son alias OIDC utilisable.
  - [x] Mettre à jour `DEPLOY_MINIKUBE.md`, le runbook Helm et `progress.md` pour le déploiement backend-only.
  - [x] Vérifier `helm lint` sur les 15 charts restants et le rendu des 56 manifests Helmfile : aucun chart/release frontend ni Vault ; host aliases backend S3/OIDC conservés.
  - [x] Committer uniquement les fichiers de cette tâche, sans inclure le fichier frontend déjà staged.
- [ ] **Audit du déploiement Helm Minikube** :
  - [x] Comparer les charts/Helmfile aux configurations applicatives actuelles (RustFS, Gorse, Web Push, HTTP local, images et ports).
  - [x] Valider `helm lint` sur les charts `cybertech-app`, `elasticsearch`, `front-app`, `grafana`, `gorse`, `keycloak`, `loki`, `localstack` (legacy), `mailpit`, `mongodb`, `mysql`, `moderation-api`, `redis`, `rustfs`, `stripe` et `vault` (inactive), puis rendre le Helmfile avec des valeurs d'exemple.
  - [x] Ajouter les charts RustFS/Gorse ; corriger les versions Elasticsearch/MongoDB, les secrets Spring, l'issuer/callback OIDC, CORS, les hôtes HTTP et les URLs de santé/Swagger.
  - [x] Mettre à jour `DEPLOY_MINIKUBE.md` et `src/main/resources/k8s/helm/README.md`.
  - [ ] Appliquer les releases backend-only et tester authentification/OIDC, upload et lecture d'image dans Minikube (cluster arrêté).
  - [x] Vérifier le diff de cette tâche puis committer uniquement ses fichiers, en préservant les changements préexistants.
- [x] **Étendre les attributs des cinq catégories** :
  - [x] Mettre à jour les schémas par défaut de `ProductCategorySchemaInitializer` en gardant tous les nouveaux champs facultatifs.
  - [x] Ajouter et exécuter une migration SQL ciblée des cinq schémas existants dans `mysqlEcommerce`.
  - [x] Adapter les cinq mappeurs de `dataLoader.py` aux champs LDLC, unités normalisées et booléens.
  - [x] Tester les schémas Java et les conversions Python, puis contrôler les produits scrapés existants.
- [x] **Reprise manuelle du scraper par catégorie et position** : ajouter `--resume-category` + `--resume-after`, conserver un index stable dans la progression, tester les URLs déjà enregistrées et documenter l'usage.
- [x] **Scraper LDLC — cible de cette session (< 2 h estimées, environ 30 min)** :
  - [x] `src/main/java/com/novatech/cybertech/utils/scrapper/laptopScrapper.py` — récupérer un JSON temporaire valide après échec Windows de `os.replace`, réessayer les verrous transitoires et signaler clairement un verrou persistant.
  - [x] `src/main/java/com/novatech/cybertech/utils/scrapper/test_laptopScrapper.py` — tester sauvegarde atomique, retry, conservation/récupération des données temporaires (4 tests réussis).
  - [x] Package `com.novatech.cybertech.utils.scrapper` (script Python embarqué; pas de classe Java ou module Maven à tester) — tests Python ciblés et `py_compile` réussis.
  - [x] `CLAUDE.md` et `progress.md` — normes demandées et checkpoint de progression mis à jour.
- [x] Vérifier le workflow GitHub Actions et les exigences du POM Maven racine.
- [x] Aligner le workflow sur le wrapper Maven et Java 26.
- [x] Valider le wrapper et le build Maven du module racine `com.novatech.cybertech` (tests Surefire; les tests Failsafe ne sont pas activés sans le profil d'intégration).
- [x] Mettre à jour `progress.md` avec le résultat et les prochaines étapes.

## Web Push

- [x] Implémenter l'entité et le dépôt d'abonnements, le service d'inscription/révocation et l'API authentifiée (JPA, repository, service, DTO, controller/spec).
- [x] Implémenter la configuration VAPID, la validation des endpoints Web Push, le processeur push et son intégration au système de notification.
- [x] Déclencher le push de confirmation de paiement et d'expédition uniquement après commit.
- [x] Ajouter les tests unitaires de services/processeur/listeners et tests MVC d'abonnement; exécuter les tests ciblés puis `.\mvnw.cmd -B clean verify` (BUILD SUCCESS, 2243 tests, 0 échec, 0 erreur, 15 ignorés).
- [x] Documenter la configuration front/VAPID requise et mettre à jour `progress.md`.
- [ ] Intégrer le Service Worker et l'interface d'abonnement dans le dépôt frontend, configurer les clés VAPID dans Vault et valider les notifications sur un navigateur réel.
- [ ] Vérifier le diff et l'état Git puis committer uniquement les changements de cette tâche, sans embarquer les fichiers déjà staged/non suivis.

## Web Push — correctifs de revue (2026-10-14)

- [x] 1. Enregistrer le fournisseur BouncyCastle (sinon chaque envoi échoue en `NoSuchProviderException`).
- [x] 2. Un envoi par appareil (contexte de notification ciblé sur un abonnement) : un échec ne renvoie plus le push aux autres appareils.
- [x] 3. Le push n'est plus un canal favori : toujours envoyé en plus de l'e-mail/SMS ; `PUSH_NOTIFICATION` refusé à l'inscription, repli sur EMAIL pour les comptes existants.
- [x] 4. Envoi asynchrone avec délai maximal configurable (client HTTP async partagé + timeout ; `PushService#sendAsync` est déprécié et sans timeout).
- [x] 5. 5 appareils maximum par utilisateur (le plus ancien est remplacé).
- [x] 6. `PushService` construit une seule fois ; chemin de la page commande en propriété.
- [x] 7. CVE : jose4j 0.7.9 → 0.9.7, bcprov-jdk18on 1.86, exclusion de async-http-client / jcommander (inutilisés).
- [x] 8. Suppression : vérifier explicitement que l'abonnement appartient à l'appelant (404 / 403).
- [x] 9a. Tests ciblés (88 verts, dont un test réel du gateway sans mock), OpenAPI régénéré, dossier Postman « Push notifications », `docs/web-push.md`.
- [x] 9b. `mvnw test` complet (2281 tests, 0 échec), progress.md, commit.

## Prompt 10 — carte enregistrée chez Stripe (2026-10-14)

Estimation : tout le prompt tient dans une session (le paiement passe par un seul point,
`PaymentServiceImp.processPayment`). Ordre : code → tests unitaires → ITs → docs → commit.

- [x] 1. `StripeCardGateway` (interface + impl SDK) : Customer, SetupIntent, PaymentMethod (retrieve, attach, update, detach), défaut du Customer.
- [x] 2. `UserEntity.stripeCustomerId` (Customer créé à la première demande, clé d'idempotence par utilisateur).
- [x] 3. `POST /bank-card/setup-intent` → `{ clientSecret, publishableKey }` (`stripe.publishable-key`).
- [x] 4. `POST /bank-card/add` `{ setupIntentId }` : SetupIntent du Customer de l'appelant (sinon 403) et `succeeded` (sinon 400) ; carte remplacée en place, ancienne détachée.
- [x] 5. `BankCardEntity` : `stripePaymentMethodId` ajouté, `encryptedNumber` retiré ; script SQL (purge des cartes sans PaymentMethod + drop colonne).
- [x] 6. `PUT /bank-card/update` et `DELETE` (utilisateur et admin) répercutés chez Stripe.
- [x] 7. Paiement : PaymentIntent avec `customer` + `payment_method` de la carte, `off_session`, `confirm` ; `stripe.payment-method` supprimé ; `decline_code` loggé.
- [x] 8. Sans carte utilisable : 404 `BANK_CARD_NOT_FOUND` à place / retry-payment (OpenAPI), pas au devis.
- [x] 9. Inscription : `bankCardCreationRequestDto` retiré de `UserCreateRequestDto`.
- [x] 10. Webhook : métadonnée `order_uuid` toujours posée (test).
- [x] 11. Tests unitaires (processeur, service carte, gateway, controller), ITs (flux carte, commande 4242 → PAID, refus → retry → PAID), `mvnw test`.
- [x] 12. OpenAPI, Postman, progress.md, commit (2328 tests unitaires + 82 ITs verts, gate JaCoCo OK).

## Décisions de revue (2026-10-14, suite)

- [x] 5. Web Push : 4xx définitifs (400, 401, 403, 413...) → notification FAILED sans retry ni rejeu batch (404/410 = abonnement supprimé, 408/429/5xx = réessayable).
- [x] 7. Handler e-mail ORDER_UPDATE (gabarit + tests).
- [x] 12. S3 local : LocalStack → RustFS (MinIO plus distribué) (volume persistant, console web), config, docs.
- [x] 2. Base de dev : purge des cartes héritées + cartes de test Stripe pour les utilisateurs (script rejouable) + doc des cartes de test.
- [x] 14. Supprimer la branche `claude/session-2026-09-25-fixes`.
- [x] Bug Stripe `payment_method_types` corrigé, paiements réels vérifiés.
- [x] Tests (2353 verts), progress.md, commit.

## Retour à la carte saisie + règle 1111 / 0000 (2026-10-14)

Décision du propriétaire : abandon de la carte enregistrée chez Stripe (prompt 10). La carte est de
nouveau saisie, chiffrée (AES/GCM) et stockée par le backend. Stripe et le webhook restent.

- [x] 1. Revert de `99abb53` (setup-intent, Customer, PaymentMethod, gateway, migration) en gardant les apports ultérieurs (push, ORDER_UPDATE, RustFS).
- [x] 2. Règle de paiement : numéro uniquement en `1` → PaymentIntent `pm_card_visa` (réussi) ; tout autre numéro (dont `0000…`) → carte de test Stripe refusée. Webhook inchangé.
- [x] 3. Garder : carte à l'inscription, `retry-payment` sans carte → 404 avant réservation du stock.
- [x] 4. Base de dev : `encryptedNumber` rétabli, colonnes Stripe retirées, cartes `1111…` chiffrées pour les 7 comptes.
- [x] 5. Docs (cartes de test, prompt 10 abandonné), OpenAPI, Postman, tests, progress.md, commit.

## OrderValidationDto — extraction des données bancaires (2026-10-16)

Estimation : périmètre estimé à moins de 2 h, probablement 20–30 min. Aucun sous-agent requis.

- [x] `com.novatech.cybertech.dto.data` — créer `BankCardValidationDto` avec les seules données consommées par la validation (`expiryDate`).
- [x] `OrderValidationDto`, `BankCardValidityValidator`, `OrderManagementServiceImp` — remplacer l'entité bancaire par le sous-DTO et projeter l'entité au point de construction.
- [x] Tests : `BankCardValidityValidatorTest`, `OrderCreationTransactionalDelegateImpTest`, `ActiveUserValidatorTest`, `ChainableOrderValidatorTest` — adapter les constructions et vérifier la projection de l'expiration.
- [x] Lancer les tests ciblés Maven (31 verts) puis `.\mvnw.cmd -B test` (2 321 tests, 0 échec, 15 ignorés).
- [x] Actualiser `progress.md`, vérifier le diff et committer uniquement les fichiers de cette tâche.

## Revalidation des attributs lors du changement de catégorie (2026-10-17)

- [x] Examiner le chemin `ProductManagementServiceImp.update` et ses tests de modification de produit.
- [x] Revalider les attributs existants contre la nouvelle catégorie quand la requête change la catégorie sans fournir `attributes`.
- [x] Ajouter des tests pour catégorie seule (valide/invalide) et préserver le comportement de mise à jour des attributs.
- [x] Exécuter `ProductManagementServiceImpTest` : 22 tests verts.
- [x] Exécuter la suite complète Maven : 2 323 tests, 0 échec, 15 ignorés.
- [x] Actualiser `progress.md`, vérifier le diff et committer uniquement les fichiers de cette correction.

## Remplacement de LocalStack par RustFS — environnement Docker local (2026-10-19)

Périmètre proposé : le lancement local Docker uniquement. Le déploiement Kubernetes/Helm et
`application-prod.properties` restent sur leur configuration actuelle tant qu'un changement de
ce périmètre n'est pas demandé. Estimation initiale : 45 à 90 minutes, dans une session de 2 h.

- [x] `src/main/resources/docker/docker-compose.yml` — retirer le service `localstack` et son volume ; conserver `rustfs` et son volume persistant ; ajouter/configurer une initialisation idempotente du bucket `cybertech-products` (policy de lecture et CORS nécessaires au front), avec attente de disponibilité de RustFS.
- [x] `src/main/resources/application.properties` — faire pointer le profil local sur `http://localhost:9000`, garder le mode path-style, et utiliser les variables d'environnement RustFS sans ajouter de secret au dépôt.
- [x] `LOCAL_LAUNCH_CHECKLIST.md` et `readme.md` — remplacer les instructions/URLs de démarrage local LocalStack par RustFS (API `localhost:9000`, console `localhost:9001`) ; conserver les références Kubernetes LocalStack.
- [x] Vérifier la transition des images existantes — le bucket LocalStack courant est vide ; les URLs enregistrées en `localhost:4566` ne sont pas migrables depuis ce bucket et les images des produits doivent être rechargées. Le front doit employer l'hôte `localhost:9000`.
- [x] Tests Maven ciblés (34 tests, 0 échec) et smoke RustFS : initialisation du bucket, policy publique, upload, GET anonyme avec CORS, suppression ; vérifier le volume Docker nommé `docker_rustfs_data` monté sur `/data`. Le conteneur n'a pas été redémarré pour ne pas interrompre RustFS déjà utilisé.
- [x] Vérifier les références restantes à LocalStack : elles concernent uniquement Helm/Kubernetes, la configuration prod et l'historique.
- [x] Mettre à jour `progress.md` ; valider `docker compose config --quiet` et `git diff --check`.


## Montée Spring Boot 4.2.0 + session performance (2026-11-30)

Estimation : montée Boot ~30 min ; performance ~1 h 30 (3 sous-agents séquentiels). Tient dans une session de 2 h.

### Montée Boot 4.2.0 / Spring Cloud 2026.0.0
- [x] Cause des ITs rouges : Boot 4.2 retire la fabrique de connexion pour `org.testcontainers.containers.MongoDBContainer` (Testcontainers 1.x) ; le pom mélangeait le cœur Testcontainers 2.0.5 (BOM Boot) et des modules 1.21.x.
- [x] `pom.xml` — modules Testcontainers 2.x (`testcontainers-mysql`, `-mongodb`, `-elasticsearch`, `-junit-jupiter`) sans version, gérés par le BOM Boot.
- [x] `TestcontainersConfiguration` — `org.testcontainers.mongodb.MongoDBContainer`, `org.testcontainers.mysql.MySQLContainer`.
- [x] Contrôle de compatibilité Spring Cloud : 2026.0.0 cible Boot 4.2.x et le vérificateur est désactivé par défaut — aucune propriété à ajouter.
- [x] `OrderFlowIT` vert (19/19).
- [x] Suite unitaire complète + seuil JaCoCo (3 156 tests, 0 échec, 17 ignorés) ; démarrage en `ddl-auto=validate` OK.

### Performance
- [x] `UserEntity` — retirer les `@OneToOne` non propriétaires `cartEntity` / `bankCardEntity` (chargés à chaque lecture d'utilisateur : 2 requêtes de plus par utilisateur) ; passer par `CartRepository` / `BankCardRepository`. Fait (`e8692c6`) : 3 158 tests verts, ITs Cart/Order/BankCard/UserRegistration verts.
- [x] `GorseSyncTasklet` — synchronisation incrémentale sur `updatedAt` (filigrane) au lieu de `findAll` toutes les 15 min.
- [x] `ProductRepository.findBestSellers` — ne compter que les commandes réellement vendues ; cache.
- [x] Migration d'index : ajouts (stock, commande, paiement, notification ; l'avis est déjà couvert) et suppression des doublons. Fait : `2026-11-30-performance-indexes.sql`, idempotente, appliquée en local.
- [x] Réglages Hibernate/JDBC : `open-in-view=false`, `default_batch_fetch_size`, `jdbc.batch_size`, `order_inserts/updates`, `rewriteBatchedStatements`.
- [x] Tests après chaque sous-agent, mesure `performance_schema`, `progress.md`, commit.
