package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.request.stripe.StripeWebhookEventDto;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.ProcessedWebhookEventEntity;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.entities.enums.PaymentOutboxEventType;
import com.novatech.cybertech.events.PaymentFailedEvent;
import com.novatech.cybertech.events.PaymentRefundedEvent;
import com.novatech.cybertech.events.PaymentSucceededEvent;
import com.novatech.cybertech.exceptions.PaymentNotFoundException;
import com.novatech.cybertech.repositories.PaymentAttemptRepository;
import com.novatech.cybertech.repositories.ProcessedWebhookEventRepository;
import com.novatech.cybertech.services.core.PaymentOutboxService;
import com.novatech.cybertech.services.core.PaymentWebhookService;
import com.novatech.cybertech.services.core.RefundFailureService;
import com.novatech.cybertech.utils.OrderPaymentUtils;
import com.stripe.exception.EventDataObjectDeserializationException;
import com.stripe.model.Charge;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.PaymentIntent;
import com.stripe.model.Refund;
import com.stripe.model.StripeObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

import static com.novatech.cybertech.constants.CyberTechAppConstants.STRIPE_METADATA_ORDER_UUID;

/**
 * Default implementation of {@link PaymentWebhookService}.
 *
 * <p><b>Idempotency</b>: every successful invocation appends a
 * {@link ProcessedWebhookEventEntity} keyed on {@code event.getId()}. A subsequent delivery of the
 * same event short-circuits at the very top — no DB mutation, no domain event re-published. The
 * unique constraint on the ledger column also serves as a race-safe second line of defence when
 * two concurrent deliveries beat the existence check.
 *
 * <p><b>Environment safety</b>: the {@code livemode} flag of every event is matched
 * against the deployment-level {@code stripe.livemode} property. A mismatch is logged at SEVERE
 * (a misconfigured prod-secret leaking into a test env would otherwise mutate real-money
 * payments) and the event is dropped without processing.
 *
 * <p><b>Domain events</b>: {@code payment_intent.succeeded} publishes
 * {@link PaymentSucceededEvent} (consumed by the order-confirmation listener, which flips the order
 * to PAID; {@code ShipAllPaidOrdersTasklet} ships it once its modification window is over).
 * {@code payment_intent.payment_failed} publishes {@link PaymentFailedEvent}.
 * {@code charge.refunded} publishes {@link PaymentRefundedEvent}. {@code refund.failed} (a refund
 * Stripe accepted that the bank refused later) is applied at once by {@link RefundFailureService}
 * (refund row FAILED, return reopened, admin alert), in this transaction.
 *
 * <p><b>Foreign events</b>: the Stripe test account is shared, so {@code stripe listen} also
 * forwards the payments of other integrations. A payment event without our {@code order_uuid}
 * metadata was not created by this application: it is logged at WARN and ignored (no ledger row).
 *
 * <p><b>Transactional outbox</b>: each handled outcome is also written to the payment outbox
 * ({@link PaymentOutboxService#recordPending}) in this same transaction, and the published event
 * carries the row uuid. Stripe gets its 200 only once the outcome is durable: the AFTER_COMMIT
 * listener applies the row at once, and {@code PaymentOutboxRecoveryTasklet} applies it later if
 * the listener never ran or failed (see {@code docs/payment-outbox.md}).
 *
 * <p><b>Terminal-state guard</b>: out-of-order Stripe deliveries (e.g. SUCCESS then a
 * delayed FAILED for the same {@code pi_*}) MUST NOT regress a payment row from SUCCESS to FAILED.
 * The failure handler short-circuits in that case.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentWebhookServiceImp implements PaymentWebhookService {

    private static final String CHARGE_REFUNDED = "charge.refunded";
    private static final String PAYMENT_INTENT_SUCCEEDED = "payment_intent.succeeded";
    private static final String PAYMENT_INTENT_PAYMENT_FAILED = "payment_intent.payment_failed";
    private static final String REFUND_FAILED = "refund.failed";
    private static final Set<String> PAYMENT_EVENT_TYPES = Set.of(PAYMENT_INTENT_SUCCEEDED, PAYMENT_INTENT_PAYMENT_FAILED, CHARGE_REFUNDED);

    private final ApplicationEventPublisher eventPublisher;
    private final PaymentAttemptRepository attemptRepository;
    private final ProcessedWebhookEventRepository processedWebhookEventRepository;
    private final PaymentOutboxService paymentOutboxService;
    private final RefundFailureService refundFailureService;
    // Use the Spring-managed Jackson 3 ObjectMapper instead of instantiating a new one — avoids losing global module config (Java time, custom serializers) and is cheaper than per-call construction
    private final ObjectMapper objectMapper;

    /**
     * The expected {@code livemode} value of incoming events. Defaults to {@code false} so any
     * unconfigured (test / dev) deployment refuses to process real-money events. Production must
     * explicitly opt-in via {@code stripe.livemode=true}.
     */
    @Value("${stripe.livemode:false}")
    private boolean expectedLivemode;

    /**
     * Process a Stripe webhook event end-to-end.
     *
     * <p>Order of operations:
     * <ol>
     *   <li>Dedup: short-circuit if {@code event.getId()} is already in the ledger.</li>
     *   <li>Livemode gate: skip the event if its {@code livemode} disagrees with the configured
     *       deployment mode.</li>
     *   <li>Dispatch on {@code event.getType()} to the matching per-type handler.</li>
     *   <li>Append a {@link ProcessedWebhookEventEntity} row to seal the dedup ledger.</li>
     * </ol>
     *
     * <p>The whole flow runs in a single Spring-managed transaction so that the ledger insert and
     * the side-effects of the handler commit atomically. Any thrown exception rolls back BOTH the
     * payment-row update and the ledger insert, preserving a clean retry surface for Stripe.
     *
     * @param event        the parsed Stripe {@link Event}
     * @param eventPayload the raw HTTP body — required because the rich
     *                     {@link StripeWebhookEventDto} (carrying {@code metadata.order_uuid}) is
     *                     parsed from the wire-bytes, not the typed SDK object
     */
    @Override
    @Transactional
    public void handleEvent(final Event event, final String eventPayload) {

        final String stripeEventId = event.getId();

        if (processedWebhookEventRepository.existsByStripeEventId(stripeEventId)) {
            log.info("Stripe webhook dedup hit; skipping already-processed event id={}", stripeEventId);
            return;
        }

        if (!isLivemodeAcceptable(event)) {
            log.error("SEVERE: Stripe livemode mismatch — dropping event id={}, type={}, eventLivemode={}, expectedLivemode={}. " + "A misconfigured webhook secret may be sending production events to a test environment (or vice-versa).", stripeEventId, event.getType(), event.getLivemode(), expectedLivemode);
            return;
        }

        final StripeWebhookEventDto stripeWebhookEventDto = objectMapper.readValue(eventPayload, StripeWebhookEventDto.class);

        if (PAYMENT_EVENT_TYPES.contains(event.getType())
                && OrderPaymentUtils.extractMetadata(stripeWebhookEventDto, STRIPE_METADATA_ORDER_UUID) == null) {
            log.warn("Stripe event id={} type={} has no {} metadata: not created by this application (shared Stripe account) — ignored",
                    stripeEventId, event.getType(), STRIPE_METADATA_ORDER_UUID);
            return;
        }

        boolean handled = false;

        switch (event.getType()) {

            case PAYMENT_INTENT_SUCCEEDED -> {
                handlePaymentSucceeded(event, stripeWebhookEventDto);
                handled = true;
            }

            case PAYMENT_INTENT_PAYMENT_FAILED -> {
                handlePaymentFailed(event, stripeWebhookEventDto);
                handled = true;
            }

            case CHARGE_REFUNDED -> {
                handleRefund(event, stripeWebhookEventDto);
                handled = true;
            }

            // Its refund metadata is not the PaymentIntent's: a foreign refund is told apart by its
            // id, unknown to the payment table (not recorded either, as the other foreign events).
            case REFUND_FAILED -> handled = handleRefundFailed(event);

            default -> log.info("Unhandled Stripe event type: {}", event.getType());
        }

        // Only seal the dedup ledger for handled event types. Unknown event types must remain
        // un-recorded so that, when a handler is later added, Stripe's retries are not silently
        // dropped by the dedup short-circuit at the top of this method.
        if (handled) {
            recordEventAsProcessed(stripeEventId);
        }
    }

    /**
     * Compares the event's {@code livemode} flag against the configured deployment mode. A null
     * {@code livemode} on the event is treated as "test" ({@code false}) since the Stripe API
     * always sets the field for real events; absence indicates a malformed / non-Stripe payload.
     *
     * @param event the parsed Stripe {@link Event}
     * @return {@code true} if the event's livemode matches the deployment, {@code false} otherwise
     */
    private boolean isLivemodeAcceptable(final Event event) {

        final Boolean eventLivemode = event.getLivemode();
        final boolean effective = eventLivemode != null && eventLivemode;
        return effective == expectedLivemode;
    }

    /**
     * Handle {@code payment_intent.succeeded}. Flips the payment row to {@link PaymentAttemptStatus#SUCCESS}
     * (no-op if already SUCCESS) and publishes {@link PaymentSucceededEvent} for the order-confirmation
     * listener.
     *
     * @param event the parsed Stripe {@link Event}
     * @param dto   the rich application-level DTO parsed from the raw payload
     */
    private void handlePaymentSucceeded(final Event event, final StripeWebhookEventDto dto) {

        final PaymentIntent intent = (PaymentIntent) deserializeDataObject(event);

        final String stripePaymentID = intent.getId();
        updatePaymentStatusGuarded(stripePaymentID, PaymentAttemptStatus.SUCCESS, event.getId());

        final UUID outboxUuid = paymentOutboxService.recordPending(PaymentOutboxEventType.SUCCEEDED, event.getId(), dto);
        eventPublisher.publishEvent(new PaymentSucceededEvent(dto, outboxUuid));
    }

    /**
     * Handle {@code payment_intent.payment_failed}. Includes the terminal-state guard:
     * if the payment row is already {@link PaymentAttemptStatus#SUCCESS} the failure is dropped
     * (out-of-order Stripe delivery — SUCCESS is terminal once the order has been moved to PAID).
     * Otherwise flips the row to {@link PaymentAttemptStatus#FAILED} and publishes
     * {@link PaymentFailedEvent} for the listener that releases the held stock.
     *
     * @param event the parsed Stripe {@link Event}
     * @param dto   the rich application-level DTO parsed from the raw payload
     */
    private void handlePaymentFailed(final Event event, final StripeWebhookEventDto dto) {

        final PaymentIntent intent = (PaymentIntent) deserializeDataObject(event);

        final String stripePaymentID = intent.getId();

        final PaymentEntity existing = attemptRepository.findByStripePaymentID(stripePaymentID)
                .orElseThrow(() -> new PaymentNotFoundException("Payment attempt not found for stripePaymentID: " + stripePaymentID));

        if (existing.getStatus() == PaymentAttemptStatus.SUCCESS) {
            log.warn("ignoring out-of-order failure for already-succeeded payment stripePaymentID={}", stripePaymentID);
            return;
        }

        existing.setStatus(PaymentAttemptStatus.FAILED);
        existing.setProviderEventId(event.getId());
        attemptRepository.save(existing);
        log.info("Payment updated: stripePaymentID={}, status={}", stripePaymentID, PaymentAttemptStatus.FAILED);

        final UUID outboxUuid = paymentOutboxService.recordPending(PaymentOutboxEventType.FAILED, event.getId(), dto);
        eventPublisher.publishEvent(new PaymentFailedEvent(dto, outboxUuid));
    }

    /**
     * Handle {@code charge.refunded}. Publishes {@link PaymentRefundedEvent} for the listener that
     * decides — from the order's own PAYMENT/REFUND rows — whether the order is now fully refunded
     * (status {@code REFUNDED} + stock release) or only partially.
     *
     * <p>The original PAYMENT row is deliberately left {@code SUCCESS}: the money WAS captured, and
     * refunds are tracked by their own REFUND rows. This event also fires for a PARTIAL refund
     * (e.g. {@code updateOrder} removing an item); flipping the payment row to {@code REFUNDED}
     * made every "amount paid" computation drop it, so the listener saw a negative net paid and
     * treated a 30-out-of-100 refund as a full one (order REFUNDED, kept items' stock released), a
     * later {@code updateOrder} re-charged the full total, and {@code cancelOrder} found nothing
     * left to refund.
     *
     * @param event the parsed Stripe {@link Event}
     * @param dto   the rich application-level DTO parsed from the raw payload
     */
    private void handleRefund(final Event event, final StripeWebhookEventDto dto) {

        final Charge charge = (Charge) deserializeDataObject(event);
        log.info("Charge refunded: stripePaymentID={}, amountRefunded={}", charge.getPaymentIntent(), charge.getAmountRefunded());

        final UUID outboxUuid = paymentOutboxService.recordPending(PaymentOutboxEventType.REFUNDED, event.getId(), dto);
        eventPublisher.publishEvent(new PaymentRefundedEvent(dto, outboxUuid));
    }

    /**
     * Handle {@code refund.failed}: see {@link RefundFailureService#handleRefundFailed}.
     *
     * @return {@code false} for a refund this application did not create (ignored, not recorded)
     */
    private boolean handleRefundFailed(final Event event) {

        final Refund refund = (Refund) deserializeDataObject(event);
        log.warn("Refund failed: stripeRefundID={}, paymentIntent={}, reason={}", refund.getId(), refund.getPaymentIntent(), refund.getFailureReason());

        final boolean ours = refundFailureService.handleRefundFailed(refund.getId(), refund.getFailureReason(), event.getId());
        if (!ours) {
            log.warn("Stripe event id={} refund.failed for unknown refund {}: not created by this application (shared Stripe account) — ignored",
                    event.getId(), refund.getId());
        }
        return ours;
    }

    /**
     * Deserializes the {@code event.data.object} into a {@link StripeObject}, tolerating the
     * API-version skew that occurs in practice between a Stripe account's pinned {@code api_version}
     * (set in the dashboard) and the Stripe SDK's bundled API version.
     *
     * <p>{@link EventDataObjectDeserializer#getObject()} returns {@code Optional.empty()} when the
     * event's {@code api_version} differs from the SDK-bundled one — a hard match check that
     * regularly trips the test fixtures and any prod account that hasn't upgraded its api_version
     * to match the latest SDK release. We fall back to {@link EventDataObjectDeserializer#deserializeUnsafe()}
     * which bypasses the api-version match guard. Stripe schemas are forward-compatible by design;
     * an unmatched field would surface as a {@link EventDataObjectDeserializationException} rather
     * than corrupt data.
     *
     * @param event the parsed Stripe {@link Event}
     * @return the deserialized {@link StripeObject} (caller casts to {@link PaymentIntent} or {@link Charge})
     */
    private StripeObject deserializeDataObject(final Event event) {
        final EventDataObjectDeserializer deserializer = event.getDataObjectDeserializer();
        return deserializer.getObject().orElseGet(() -> {
            try {
                return deserializer.deserializeUnsafe();
            } catch (final EventDataObjectDeserializationException ex) {
                throw new IllegalStateException(
                        "Failed to deserialize Stripe event data object (eventId=" + event.getId()
                                + ", type=" + event.getType()
                                + ", eventApiVersion=" + event.getApiVersion() + ")",
                        ex);
            }
        });
    }

    /**
     * Loads the payment row by Stripe payment id, flips its status, and persists the change. Used
     * by the success path. The failure path uses an inline variant because of its additional
     * terminal-state guard.
     *
     * @param stripePaymentID the {@code pi_*} identifier from the Stripe event
     * @param status          the new {@link PaymentAttemptStatus}
     * @param stripeEventID   the {@code event.getId()} for audit
     * @return the persisted {@link PaymentEntity}
     */
    private PaymentEntity updatePaymentStatusGuarded(final String stripePaymentID, final PaymentAttemptStatus status, final String stripeEventID) {

        final PaymentEntity attempt = attemptRepository
                .findByStripePaymentID(stripePaymentID)
                .orElseThrow(() -> new PaymentNotFoundException("Payment attempt not found for stripePaymentID: " + stripePaymentID));

        attempt.setStatus(status);
        attempt.setProviderEventId(stripeEventID);
        final PaymentEntity saved = attemptRepository.save(attempt);

        log.info("Payment updated: stripePaymentID={}, status={}", stripePaymentID, status);
        return saved;
    }

    /**
     * Persists the {@link ProcessedWebhookEventEntity} ledger row for the given Stripe event id.
     * Wrapped in the calling transaction so that the dedup row commits atomically with the
     * side-effects above it.
     *
     * @param stripeEventId the {@code event.getId()} returned by the Stripe SDK
     */
    private void recordEventAsProcessed(final String stripeEventId) {

        final ProcessedWebhookEventEntity ledgerRow = ProcessedWebhookEventEntity.builder()
                .stripeEventId(stripeEventId)
                .processedAt(LocalDateTime.now())
                .build();
        processedWebhookEventRepository.save(ledgerRow);
    }
}
