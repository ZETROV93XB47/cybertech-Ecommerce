package com.novatech.cybertech.services.implementation.payment.core;

import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.fixtures.builders.BankCardEntityBuilder;
import com.novatech.cybertech.exceptions.BankCardNotFoundException;
import com.novatech.cybertech.services.core.CardEncryptionService;
import com.novatech.cybertech.repositories.BankCardRepository;
import com.novatech.cybertech.dto.data.PaymentAttemptResult;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.entities.enums.PaymentType;
import com.novatech.cybertech.entities.enums.TransactionType;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.entities.valueObjects.Money;
import com.novatech.cybertech.exceptions.PaymentAlreadyCompletedForThisOrderException;
import com.novatech.cybertech.exceptions.PaymentNotFoundException;
import com.novatech.cybertech.exceptions.PaymentProcessingException;
import com.novatech.cybertech.factory.PaymentStrategyFactory;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.PaymentEntityBuilder;
import com.novatech.cybertech.fixtures.dto.PaymentDtoFixtures;
import com.novatech.cybertech.repositories.PaymentAttemptRepository;
import com.novatech.cybertech.services.core.IdempotencyKeyServiceGenerator;
import com.novatech.cybertech.services.core.PaymentAttemptProcessor;
import com.novatech.cybertech.services.implementation.PaymentServiceImp;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link PaymentServiceImp}.
 *
 * Skeptical audit context (per progress.md):
 * <ul>
 *   <li>One defect remains open, with only a partial fix in the current source.</li>
 *   <li>Null idempotency key is not guarded (status: open).</li>
 *   <li>Null order causes NPEs (status: open).</li>
 *   <li>Three further defects are fixed (verified in StripePaymentAttemptProcessorTest).</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class PaymentServiceImpTest {

    @Mock
    private PaymentStrategyFactory paymentStrategyFactory;

    @Mock
    private PaymentAttemptRepository paymentAttemptRepository;

    @Mock
    private IdempotencyKeyServiceGenerator idempotencyKeyService;

    @Mock
    private PaymentAttemptProcessor processor;

    @Mock
    private BankCardRepository bankCardRepository;

    @Mock
    private CardEncryptionService cardEncryptionService;

    private static final String PAYING_PM = "pm_card_visa";

    /** Every buyer has a 1111... card (pays) unless a test says otherwise. */
    @org.junit.jupiter.api.BeforeEach
    void stubBuyerCard() {
        org.mockito.Mockito.lenient().when(bankCardRepository.findByUserEntity_Id(any()))
                .thenReturn(Optional.of(BankCardEntityBuilder.aValidBankCardBuilder().encryptedNumber("enc").build()));
        org.mockito.Mockito.lenient().when(cardEncryptionService.decrypt("enc")).thenReturn("1111111111111111");
    }

    @InjectMocks
    private PaymentServiceImp service;

    // ---------- helpers ----------

    private OrderEntity newOrder() {
        return OrderEntityBuilder.aValidOrderBuilder()
                .uuid(UUID.randomUUID())
                .userEntity(UserEntityBuilder.aValidUserBuilder().id(42L).build())
                .build();
    }

    private Money tenEur() {
        return new Money(new BigDecimal("10.00"), CurrencyCode.EUR);
    }

    /**
     * Repository.save returns its argument identity-mapped (mimicking JPA's behavior of returning
     * the persisted entity).
     */
    private void wireSaveReturnsArg() {
        when(paymentAttemptRepository.save(any(PaymentEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    @Nested
    @DisplayName("processPayment")
    class ProcessPayment {

        @Test
        @DisplayName("happy path: delegates to processor, persists PaymentEntity, returns it")
        void happyPath_delegatesToProcessor_persistsAndReturns() {
            final OrderEntity order = newOrder();
            final String key = "idem-" + UUID.randomUUID();
            final Money amount = tenEur();

            when(paymentAttemptRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.processPayment(order.getUuid(), amount, key, PAYING_PM))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "pi_123"));
            wireSaveReturnsArg();

            final PaymentEntity result = service.processPayment(order, PaymentType.VISA, amount, key);

            assertThat(result).isNotNull();
            assertThat(result.getStatus()).isEqualTo(PaymentAttemptStatus.SUCCESS);
            assertThat(result.getStripePaymentID()).isEqualTo("pi_123");
            assertThat(result.getIdempotencyKey()).isEqualTo(key);
            assertThat(result.getOrderEntity()).isSameAs(order);
            assertThat(result.getAmount()).isEqualTo(amount);
            assertThat(result.getPaymentType()).isEqualTo(PaymentType.VISA);
            assertThat(result.getTransactionType()).isEqualTo(TransactionType.PAYMENT);

            verify(processor, times(1)).processPayment(order.getUuid(), amount, key, PAYING_PM);
            verify(paymentAttemptRepository, times(2)).save(any(PaymentEntity.class));
        }

        @Test
        @DisplayName("save→processor→save order is preserved (InOrder)")
        void persistsBeforeAndAfterProcessor() {
            final OrderEntity order = newOrder();
            final String key = "idem-" + UUID.randomUUID();
            when(paymentAttemptRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.processPayment(any(), any(), any(), any()))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "pi_inorder"));
            wireSaveReturnsArg();

            service.processPayment(order, PaymentType.VISA, tenEur(), key);

            final InOrder ord = inOrder(paymentAttemptRepository, processor);
            ord.verify(paymentAttemptRepository).save(any(PaymentEntity.class));
            ord.verify(processor).processPayment(any(), any(), any(), any());
            ord.verify(paymentAttemptRepository).save(any(PaymentEntity.class));
        }

        @Test
        @DisplayName("duplicate detection: existing SUCCESS attempt → throws PaymentAlreadyCompletedForThisOrderException")
        void duplicate_alreadySucceeded_throws() {
            final OrderEntity order = newOrder();
            final String key = "idem-dup";
            final PaymentEntity existing = PaymentEntityBuilder.aValidPaymentBuilder()
                    .status(PaymentAttemptStatus.SUCCESS)
                    .idempotencyKey(key)
                    .build();
            when(paymentAttemptRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(existing));

            assertThatThrownBy(() -> service.processPayment(order, PaymentType.VISA, tenEur(), key))
                    .isInstanceOf(PaymentAlreadyCompletedForThisOrderException.class)
                    .hasMessageContaining("already completed");

            verify(paymentAttemptRepository, never()).save(any());
            verifyNoInteractions(paymentStrategyFactory, processor);
        }

        @Test
        @DisplayName("duplicate detection: existing PROCESSING attempt → throws PaymentAlreadyCompletedForThisOrderException")
        void duplicate_inFlight_throws() {
            final OrderEntity order = newOrder();
            final String key = "idem-inflight";
            final PaymentEntity existing = PaymentEntityBuilder.aValidPaymentBuilder()
                    .status(PaymentAttemptStatus.PROCESSING)
                    .idempotencyKey(key)
                    .build();
            when(paymentAttemptRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(existing));

            assertThatThrownBy(() -> service.processPayment(order, PaymentType.VISA, tenEur(), key))
                    .isInstanceOf(PaymentAlreadyCompletedForThisOrderException.class)
                    .hasMessageContaining("in flight");

            verify(paymentAttemptRepository, never()).save(any());
            verifyNoInteractions(paymentStrategyFactory, processor);
        }

        @Test
        @DisplayName("concurrent duplicate insert (DB unique constraint) → translated to PaymentAlreadyCompletedForThisOrderException")
        void concurrentDuplicateInsert_translatedToDomainException() {
            final OrderEntity order = newOrder();
            final String key = "idem-race";
            when(paymentAttemptRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());
            when(paymentAttemptRepository.save(any(PaymentEntity.class)))
                    .thenThrow(new DataIntegrityViolationException("uk_payment_idempotency"));

            assertThatThrownBy(() -> service.processPayment(order, PaymentType.VISA, tenEur(), key))
                    .isInstanceOf(PaymentAlreadyCompletedForThisOrderException.class);

            verifyNoInteractions(paymentStrategyFactory, processor);
        }

        @Test
        @DisplayName("retry: existing FAILED attempt for same key → re-charges (no exception)")
        void retry_existingFailedAttempt_proceedsWithNewAttempt() {
            final OrderEntity order = newOrder();
            final String key = "idem-retry";
            final PaymentEntity existing = PaymentEntityBuilder.aValidPaymentBuilder()
                    .status(PaymentAttemptStatus.FAILED)
                    .idempotencyKey(key)
                    .build();
            when(paymentAttemptRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(existing));
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.processPayment(any(), any(), any(), any()))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "pi_retry_ok"));
            wireSaveReturnsArg();

            final PaymentEntity result = service.processPayment(order, PaymentType.VISA, tenEur(), key);

            assertThat(result.getStatus()).isEqualTo(PaymentAttemptStatus.SUCCESS);
            assertThat(result.getStripePaymentID()).isEqualTo("pi_retry_ok");
            verify(processor).processPayment(any(), any(), any(), any());
        }

        @Test
        @DisplayName("processor failure (PaymentProcessingException) propagates to caller")
        void processorFailure_propagates() {
            final OrderEntity order = newOrder();
            final String key = "idem-fail";
            when(paymentAttemptRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.processPayment(any(), any(), any(), any()))
                    .thenThrow(new PaymentProcessingException("Stripe failed", null));
            wireSaveReturnsArg();

            assertThatThrownBy(() -> service.processPayment(order, PaymentType.VISA, tenEur(), key))
                    .isInstanceOf(PaymentProcessingException.class)
                    .hasMessageContaining("Stripe failed");

            // first save (CREATED→PROCESSING) happened; second save (post-processor) did not
            verify(paymentAttemptRepository, times(1)).save(any(PaymentEntity.class));
        }

        @Test
        @DisplayName("processor returns FAILED → entity persisted with FAILED status, no in-process event (webhook-only)")
        void failedOutcome_persistsFailedStatus_noEvent() {
            // Webhook-only refactor: processPayment NEVER publishes a domain event. The
            // PAYMENT_FAILED side-effect (stock release) is driven by the Stripe
            // payment_intent.payment_failed webhook, the single source of truth.
            final OrderEntity order = newOrder();
            final String key = "idem-failed-result";
            when(paymentAttemptRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.processPayment(any(), any(), any(), any()))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.FAILED, "pi_fail"));
            wireSaveReturnsArg();

            final PaymentEntity result = service.processPayment(order, PaymentType.VISA, tenEur(), key);

            assertThat(result.getStatus()).isEqualTo(PaymentAttemptStatus.FAILED);
            assertThat(result.getStripePaymentID()).isEqualTo("pi_fail");
        }

        @Test
        @DisplayName("processor returns SUCCESS → entity persisted with SUCCESS status, no in-process event (webhook-only)")
        void successOutcome_persistsSuccessStatus_noEvent() {
            // Webhook-only refactor: the PAID side-effects (commit stock / mark PAID /
            // clear cart) are driven by the Stripe payment_intent.succeeded webhook only.
            final OrderEntity order = newOrder();
            final String key = "idem-ok";
            when(paymentAttemptRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.processPayment(any(), any(), any(), any()))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "pi_ok"));
            wireSaveReturnsArg();

            final PaymentEntity result = service.processPayment(order, PaymentType.VISA, tenEur(), key);

            assertThat(result.getStatus()).isEqualTo(PaymentAttemptStatus.SUCCESS);
            assertThat(result.getStripePaymentID()).isEqualTo("pi_ok");
        }

        @Test
        @DisplayName("non-terminal status (PROCESSING) → entity persisted with PROCESSING status")
        void processingOutcome_persistsProcessingStatus() {
            final OrderEntity order = newOrder();
            final String key = "idem-proc";
            when(paymentAttemptRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.processPayment(any(), any(), any(), any()))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.PROCESSING, "pi_proc"));
            wireSaveReturnsArg();

            final PaymentEntity result = service.processPayment(order, PaymentType.VISA, tenEur(), key);

            assertThat(result.getStatus()).isEqualTo(PaymentAttemptStatus.PROCESSING);
        }

        @Test
        @DisplayName("idempotency key passed verbatim to processor (no mutation)")
        void idempotencyKeyForwardedVerbatim() {
            final OrderEntity order = newOrder();
            final String key = "idem-verbatim-XYZ-123";
            when(paymentAttemptRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.MASTERCARD)).thenReturn(processor);
            when(processor.processPayment(any(), any(), eq(key), any()))
                    .thenReturn(PaymentDtoFixtures.aSuccessfulAttemptResult());
            wireSaveReturnsArg();

            service.processPayment(order, PaymentType.MASTERCARD, tenEur(), key);

            verify(processor).processPayment(eq(order.getUuid()), any(Money.class), eq(key), eq(PAYING_PM));
        }

        @Test
        @DisplayName("null idempotencyKey is not guarded — passes null to repository (PIN current behavior)")
        void processPayment_nullIdempotencyKey_notGuarded_pin() {
            // PIN: still open. Service should reject null idempotencyKey at entry; instead it
            // calls repository.findByIdempotencyKey(null) and propagates null further.
            final OrderEntity order = newOrder();
            when(paymentAttemptRepository.findByIdempotencyKey(null)).thenReturn(Optional.empty());
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.processPayment(any(), any(), any(), any()))
                    .thenReturn(PaymentDtoFixtures.aSuccessfulAttemptResult());
            wireSaveReturnsArg();

            // current behavior: silently proceeds with null key — no IllegalArgumentException
            service.processPayment(order, PaymentType.VISA, tenEur(), null);

            verify(paymentAttemptRepository).findByIdempotencyKey(null);
            // documents the gap: a defensive guard would short-circuit here with a domain exception.
        }

        @Test
        @DisplayName("null order causes NPE on order.getUuid (PIN current behavior)")
        void processPayment_nullOrder_npe_pin() {
            // PIN: still open. Service does not validate order != null at entry.
            // The NPE surfaces from inside the entity-builder / processor call rather than as a
            // clean domain-level IllegalArgumentException.
            assertThatThrownBy(() ->
                    service.processPayment(null, PaymentType.VISA, tenEur(), "idem-null-order"))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Nested
    @DisplayName("processPayment — card number decides the outcome")
    class CardNumberRule {

        private void stubHappyPath(final String key) {
            when(paymentAttemptRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());
            wireSaveReturnsArg();
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.processPayment(any(), any(), any(), any()))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "pi_1"));
        }

        @Test
        @DisplayName("1111... card: Stripe test card that pays")
        void onesCardPays() {
            final OrderEntity order = newOrder();
            final String key = "idem-" + UUID.randomUUID();
            stubHappyPath(key);

            service.processPayment(order, PaymentType.VISA, tenEur(), key);

            verify(processor).processPayment(order.getUuid(), tenEur(), key, "pm_card_visa");
        }

        @Test
        @DisplayName("0000... card: Stripe test card that is declined")
        void zerosCardIsDeclined() {
            final OrderEntity order = newOrder();
            final String key = "idem-" + UUID.randomUUID();
            stubHappyPath(key);
            when(cardEncryptionService.decrypt("enc")).thenReturn("0000000000000000");

            service.processPayment(order, PaymentType.VISA, tenEur(), key);

            verify(processor).processPayment(order.getUuid(), tenEur(), key, "pm_card_chargeDeclined");
        }

        @Test
        @DisplayName("no card: BANK_CARD_NOT_FOUND before any attempt row or Stripe call")
        void noCardFailsBeforeAnyWrite() {
            final OrderEntity order = newOrder();
            final String key = "idem-" + UUID.randomUUID();
            when(paymentAttemptRepository.findByIdempotencyKey(key)).thenReturn(Optional.empty());
            when(bankCardRepository.findByUserEntity_Id(any())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.processPayment(order, PaymentType.VISA, tenEur(), key))
                    .isInstanceOf(BankCardNotFoundException.class);
            verify(paymentAttemptRepository, never()).save(any(PaymentEntity.class));
            verifyNoInteractions(processor);
        }
    }

    @Nested
    @DisplayName("refund")
    class Refund {

        @Test
        @DisplayName("happy path: derives refund key, delegates to processor, persists & returns")
        void happyPath() {
            final OrderEntity order = newOrder();
            final String originalKey = "idem-original";
            final String derivedRefundKey = "idem-original-refund-derived";
            final PaymentEntity originalAttempt = PaymentEntityBuilder.aValidPaymentBuilder()
                    .idempotencyKey(originalKey)
                    .stripePaymentID("pi_original")
                    .build();
            when(paymentAttemptRepository.findByIdempotencyKey(originalKey))
                    .thenReturn(Optional.of(originalAttempt));
            when(idempotencyKeyService.generateKey(eq(order.getUuid().toString()), anyList()))
                    .thenReturn(derivedRefundKey);
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.refund(order.getUuid(), tenEur(), derivedRefundKey, "pi_original"))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "re_123"));
            wireSaveReturnsArg();

            final PaymentEntity result = service.refund(order, PaymentType.VISA, tenEur(), originalKey);

            assertThat(result).isNotNull();
            assertThat(result.getStatus()).isEqualTo(PaymentAttemptStatus.SUCCESS);
            assertThat(result.getStripePaymentID()).isEqualTo("re_123");
            assertThat(result.getTransactionType()).isEqualTo(TransactionType.REFUND);
            assertThat(result.getIdempotencyKey()).isEqualTo(derivedRefundKey);
            verify(processor).refund(order.getUuid(), tenEur(), derivedRefundKey, "pi_original");
        }

        @Test
        @DisplayName("derived idempotency key is built from orderUuid + ['refund', originalKey, prior refund count]")
        void keyDerivation() {
            final OrderEntity order = newOrder();
            final String originalKey = "idem-key-deriv";
            final PaymentEntity originalAttempt = PaymentEntityBuilder.aValidPaymentBuilder()
                    .idempotencyKey(originalKey).stripePaymentID("pi_xyz").build();

            when(paymentAttemptRepository.findByIdempotencyKey(originalKey))
                    .thenReturn(Optional.of(originalAttempt));
            when(idempotencyKeyService.generateKey(anyString(), anyList()))
                    .thenReturn("derived-key");
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.refund(any(), any(), any(), any()))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "re_abc"));
            wireSaveReturnsArg();

            service.refund(order, PaymentType.VISA, tenEur(), originalKey);

            final ArgumentCaptor<String> orderUuidCap = ArgumentCaptor.forClass(String.class);
            @SuppressWarnings("unchecked")
            final ArgumentCaptor<List<String>> contextCap = ArgumentCaptor.forClass(List.class);
            verify(idempotencyKeyService).generateKey(orderUuidCap.capture(), contextCap.capture());

            assertThat(orderUuidCap.getValue()).isEqualTo(order.getUuid().toString());
            assertThat(contextCap.getValue()).containsExactly("refund", originalKey, "0");
        }

        @Test
        @DisplayName("second refund against the same payment (updateOrder partial refund, then cancelOrder) gets a NEW key, not a 409")
        void secondRefundOnSamePayment_getsDistinctKey() {
            // Regression: the key used to be derived from the original payment's key alone, so the
            // cancelOrder refund after an updateOrder partial refund reproduced the first refund's
            // key and was rejected as "already completed".
            final OrderEntity order = newOrder();
            final String originalKey = "idem-key-twice";
            final PaymentEntity originalAttempt = PaymentEntityBuilder.aValidPaymentBuilder()
                    .idempotencyKey(originalKey).stripePaymentID("pi_twice").build();

            when(paymentAttemptRepository.findByIdempotencyKey(originalKey)).thenReturn(Optional.of(originalAttempt));
            when(paymentAttemptRepository.countByOriginalPayment(originalAttempt)).thenReturn(1L);
            when(idempotencyKeyService.generateKey(anyString(), anyList())).thenReturn("derived-key-2");
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.refund(any(), any(), any(), any()))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "re_2"));
            wireSaveReturnsArg();

            final PaymentEntity result = service.refund(order, PaymentType.VISA, tenEur(), originalKey);

            assertThat(result.getStatus()).isEqualTo(PaymentAttemptStatus.SUCCESS);
            verify(idempotencyKeyService).generateKey(order.getUuid().toString(), List.of("refund", originalKey, "1"));
        }

        @Test
        @DisplayName("payment not found for original key → throws PaymentNotFoundException")
        void paymentNotFound() {
            final OrderEntity order = newOrder();
            when(paymentAttemptRepository.findByIdempotencyKey("idem-missing"))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.refund(order, PaymentType.VISA, tenEur(), "idem-missing"))
                    .isInstanceOf(PaymentNotFoundException.class)
                    .hasMessageContaining("idem-missing");

            verify(paymentAttemptRepository, never()).save(any());
            verifyNoInteractions(paymentStrategyFactory, processor, idempotencyKeyService);
        }

        @Test
        @DisplayName("duplicate detection: a refund for this original payment already succeeded → throws")
        void duplicate_refundAlreadySucceeded_throws() {
            final OrderEntity order = newOrder();
            final String originalKey = "idem-orig-dup-refund";
            final String derivedRefundKey = "idem-orig-dup-refund-derived";
            final PaymentEntity originalAttempt = PaymentEntityBuilder.aValidPaymentBuilder()
                    .idempotencyKey(originalKey).stripePaymentID("pi_x").build();
            final PaymentEntity existingRefund = PaymentEntityBuilder.aValidPaymentBuilder()
                    .status(PaymentAttemptStatus.SUCCESS)
                    .idempotencyKey(derivedRefundKey)
                    .build();
            when(paymentAttemptRepository.findByIdempotencyKey(originalKey))
                    .thenReturn(Optional.of(originalAttempt));
            when(idempotencyKeyService.generateKey(eq(order.getUuid().toString()), anyList()))
                    .thenReturn(derivedRefundKey);
            when(paymentAttemptRepository.findByIdempotencyKey(derivedRefundKey))
                    .thenReturn(Optional.of(existingRefund));

            assertThatThrownBy(() -> service.refund(order, PaymentType.VISA, tenEur(), originalKey))
                    .isInstanceOf(PaymentAlreadyCompletedForThisOrderException.class);

            verify(paymentAttemptRepository, never()).save(any());
            verifyNoInteractions(paymentStrategyFactory, processor);
        }

        @Test
        @DisplayName("concurrent duplicate refund insert (DB unique constraint) → translated to PaymentAlreadyCompletedForThisOrderException")
        void concurrentDuplicateRefundInsert_translatedToDomainException() {
            final OrderEntity order = newOrder();
            final String originalKey = "idem-orig-race-refund";
            final PaymentEntity originalAttempt = PaymentEntityBuilder.aValidPaymentBuilder()
                    .idempotencyKey(originalKey).stripePaymentID("pi_x").build();
            when(paymentAttemptRepository.findByIdempotencyKey(originalKey))
                    .thenReturn(Optional.of(originalAttempt));
            when(idempotencyKeyService.generateKey(anyString(), anyList())).thenReturn("idem-refund-race");
            when(paymentAttemptRepository.save(any(PaymentEntity.class)))
                    .thenThrow(new DataIntegrityViolationException("uk_payment_idempotency"));

            assertThatThrownBy(() -> service.refund(order, PaymentType.VISA, tenEur(), originalKey))
                    .isInstanceOf(PaymentAlreadyCompletedForThisOrderException.class);

            verifyNoInteractions(paymentStrategyFactory, processor);
        }

        @Test
        @DisplayName("processor failure (PaymentProcessingException) propagates to caller")
        void processorFailure() {
            final OrderEntity order = newOrder();
            final String originalKey = "idem-original-fail";
            final PaymentEntity originalAttempt = PaymentEntityBuilder.aValidPaymentBuilder()
                    .idempotencyKey(originalKey).stripePaymentID("pi_x").build();
            when(paymentAttemptRepository.findByIdempotencyKey(originalKey))
                    .thenReturn(Optional.of(originalAttempt));
            when(idempotencyKeyService.generateKey(anyString(), anyList()))
                    .thenReturn("idem-refund-fail");
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.refund(any(), any(), any(), any()))
                    .thenThrow(new PaymentProcessingException("Stripe refund failed", null));
            wireSaveReturnsArg();

            assertThatThrownBy(() -> service.refund(order, PaymentType.VISA, tenEur(), originalKey))
                    .isInstanceOf(PaymentProcessingException.class)
                    .hasMessageContaining("Stripe refund failed");
        }

        @Test
        @DisplayName("processor returns FAILED → entity persisted with FAILED status (no exception)")
        void processorFailedResult() {
            final OrderEntity order = newOrder();
            final String originalKey = "idem-original-failedresult";
            final PaymentEntity originalAttempt = PaymentEntityBuilder.aValidPaymentBuilder()
                    .idempotencyKey(originalKey).stripePaymentID("pi_x").build();
            when(paymentAttemptRepository.findByIdempotencyKey(originalKey))
                    .thenReturn(Optional.of(originalAttempt));
            when(idempotencyKeyService.generateKey(anyString(), anyList()))
                    .thenReturn("idem-refund-failed-result");
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.refund(any(), any(), any(), any()))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.FAILED, "re_failed"));
            wireSaveReturnsArg();

            final PaymentEntity result = service.refund(order, PaymentType.VISA, tenEur(), originalKey);
            assertThat(result.getStatus()).isEqualTo(PaymentAttemptStatus.FAILED);
            assertThat(result.getStripePaymentID()).isEqualTo("re_failed");
        }

        @Test
        @DisplayName("uses original payment's stripePaymentID for refund (not a new id)")
        void usesOriginalStripePaymentId() {
            final OrderEntity order = newOrder();
            final String originalKey = "idem-with-id";
            final PaymentEntity originalAttempt = PaymentEntityBuilder.aValidPaymentBuilder()
                    .idempotencyKey(originalKey)
                    .stripePaymentID("pi_must_use_this")
                    .build();
            when(paymentAttemptRepository.findByIdempotencyKey(originalKey))
                    .thenReturn(Optional.of(originalAttempt));
            when(idempotencyKeyService.generateKey(anyString(), anyList())).thenReturn("idem-r");
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.refund(any(), any(), any(), any()))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "re_ok"));
            wireSaveReturnsArg();

            service.refund(order, PaymentType.VISA, tenEur(), originalKey);

            verify(processor).refund(eq(order.getUuid()), eq(tenEur()), eq("idem-r"), eq("pi_must_use_this"));
        }
    }

    @Nested
    @DisplayName("documented bug pins")
    class DocumentedFindings {

        @Test
        @DisplayName("refund() persists the refund attempt and publishes no in-process event (webhook-only)")
        void refund_persistsAttempt_noEvent() {
            // The refund side-effect (mark REFUNDED / release stock) remains webhook-only:
            // refund() persists the attempt and returns; the charge.refunded webhook drives
            // the domain event. Nothing here publishes in-process.
            final OrderEntity order = newOrder();
            final String originalKey = "idem-no-refund-event";
            final PaymentEntity originalAttempt = PaymentEntityBuilder.aValidPaymentBuilder()
                    .idempotencyKey(originalKey).stripePaymentID("pi_x").build();
            when(paymentAttemptRepository.findByIdempotencyKey(originalKey))
                    .thenReturn(Optional.of(originalAttempt));
            when(idempotencyKeyService.generateKey(anyString(), anyList())).thenReturn("idem-r");
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.refund(any(), any(), any(), any()))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "re_ok"));
            wireSaveReturnsArg();

            final PaymentEntity result = service.refund(order, PaymentType.VISA, tenEur(), originalKey);

            assertThat(result.getStatus()).isEqualTo(PaymentAttemptStatus.SUCCESS);
            assertThat(result.getStripePaymentID()).isEqualTo("re_ok");
        }
    }

    @Nested
    @DisplayName("refundWithIdempotencyKey (refund of a product return)")
    class RefundWithIdempotencyKey {

        private static final String KEY = "return-0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a60";

        private PaymentEntity captured() {
            return PaymentEntityBuilder.aValidPaymentBuilder().id(5L).stripePaymentID("pi_captured").build();
        }

        @Test
        @DisplayName("new key: PROCESSING row flushed before Stripe, then the processor's status")
        void newKey_createsTheRefundRowThenCallsStripe() {
            final OrderEntity order = newOrder();
            final PaymentEntity payment = captured();
            when(paymentAttemptRepository.findByIdempotencyKey(KEY)).thenReturn(Optional.empty());
            when(paymentAttemptRepository.saveAndFlush(any(PaymentEntity.class))).thenAnswer(inv -> inv.getArgument(0));
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.refund(order.getUuid(), tenEur(), KEY, "pi_captured"))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "re_return"));
            wireSaveReturnsArg();

            final PaymentEntity result = service.refundWithIdempotencyKey(order, payment, tenEur(), KEY);

            assertThat(result.getTransactionType()).isEqualTo(TransactionType.REFUND);
            assertThat(result.getIdempotencyKey()).isEqualTo(KEY);
            assertThat(result.getOriginalPayment()).isSameAs(payment);
            assertThat(result.getStatus()).isEqualTo(PaymentAttemptStatus.SUCCESS);
            assertThat(result.getStripePaymentID()).isEqualTo("re_return");
            final InOrder ord = inOrder(paymentAttemptRepository, processor);
            ord.verify(paymentAttemptRepository).saveAndFlush(any(PaymentEntity.class));
            ord.verify(processor).refund(order.getUuid(), tenEur(), KEY, "pi_captured");
            verifyNoInteractions(idempotencyKeyService);
        }

        @Test
        @DisplayName("key already accepted by Stripe: returned as is, Stripe not called again")
        void effectiveRefund_isNotSentAgain() {
            final PaymentEntity existing = PaymentEntityBuilder.aValidPaymentBuilder().transactionType(TransactionType.REFUND)
                    .idempotencyKey(KEY).status(PaymentAttemptStatus.PROCESSING).build();
            when(paymentAttemptRepository.findByIdempotencyKey(KEY)).thenReturn(Optional.of(existing));

            assertThat(service.refundWithIdempotencyKey(newOrder(), captured(), tenEur(), KEY)).isSameAs(existing);
            verifyNoInteractions(paymentStrategyFactory, processor);
        }

        @Test
        @DisplayName("key rejected before: the same row is sent again with the same key")
        void rejectedRefund_isRetriedOnTheSameRow() {
            final OrderEntity order = newOrder();
            final PaymentEntity rejected = PaymentEntityBuilder.aValidPaymentBuilder().transactionType(TransactionType.REFUND)
                    .idempotencyKey(KEY).status(PaymentAttemptStatus.FAILED).build();
            when(paymentAttemptRepository.findByIdempotencyKey(KEY)).thenReturn(Optional.of(rejected));
            when(paymentAttemptRepository.saveAndFlush(rejected)).thenReturn(rejected);
            when(paymentStrategyFactory.getServiceFromPaymentType(PaymentType.VISA)).thenReturn(processor);
            when(processor.refund(order.getUuid(), tenEur(), KEY, "pi_captured"))
                    .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "re_retry"));
            wireSaveReturnsArg();

            final PaymentEntity result = service.refundWithIdempotencyKey(order, captured(), tenEur(), KEY);

            assertThat(result).isSameAs(rejected);
            assertThat(result.getStatus()).isEqualTo(PaymentAttemptStatus.SUCCESS);
        }

        @Test
        @DisplayName("concurrent attempt under the same key: caught by the unique constraint, Stripe not called")
        void concurrentAttempt_isRefused() {
            when(paymentAttemptRepository.findByIdempotencyKey(KEY)).thenReturn(Optional.empty());
            when(paymentAttemptRepository.saveAndFlush(any(PaymentEntity.class))).thenThrow(new DataIntegrityViolationException("uk"));

            assertThatThrownBy(() -> service.refundWithIdempotencyKey(newOrder(), captured(), tenEur(), KEY))
                    .isInstanceOf(PaymentAlreadyCompletedForThisOrderException.class);
            verifyNoInteractions(processor);
        }
    }
}
