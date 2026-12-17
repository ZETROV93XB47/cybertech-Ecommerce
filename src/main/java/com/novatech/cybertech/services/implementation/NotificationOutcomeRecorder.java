package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.data.DeliveryConfirmationPayload;
import com.novatech.cybertech.dto.data.NotificationContext;
import com.novatech.cybertech.dto.data.NotificationRedrivePayload;
import com.novatech.cybertech.dto.data.OrderConfirmationPayload;
import com.novatech.cybertech.dto.data.ReturnNotificationPayload;
import com.novatech.cybertech.dto.data.UserContactDto;
import com.novatech.cybertech.entities.NotificationEntity;
import com.novatech.cybertech.entities.enums.NotificationStatus;
import com.novatech.cybertech.repositories.NotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Single point of truth for {@link NotificationEntity} audit rows.
 *
 * <p>All listeners ({@link com.novatech.cybertech.listener.NotificationListener},
 * {@link com.novatech.cybertech.listener.OrderEventListener}) and — once
 * Phase 2 lands — the dispatcher itself route through this recorder so that
 * persistence semantics are uniform across {@code ORDER_CONFIRMATION},
 * {@code ORDER_UPDATE}, and {@code SHIPPING_CONFIRMATION} paths. Before
 * Phase 1 only the shipping listener was persisting an audit row, leaving the
 * order paths invisible to ops if delivery failed (the asymmetric-persistence
 * gap noted in the Phase 1 spec).
 *
 * <p><b>Design note:</b> the recorder NEVER throws. Persistence — even of a
 * row whose redrive payload could not be serialized — must succeed best-effort
 * because losing an audit row is strictly worse than persisting one with a
 * null {@code payload}. Failures during JSON serialization are logged at WARN
 * but the row is still saved. Failures during the actual repository save are
 * NOT swallowed because they indicate an infrastructure problem the caller
 * should surface; however the listeners themselves catch broadly so an async
 * commit-side error never propagates back into the originating thread.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationOutcomeRecorder {

    /**
     * Cap on a single entry appended to {@link NotificationEntity#getErrorHistory()} — the column
     * itself is unbounded {@code TEXT}, but one huge exception message (e.g. a full stack trace
     * sneaking into {@code Throwable#getMessage()}) shouldn't be allowed to dominate the log.
     */
    private static final int ERROR_ENTRY_MAX_LENGTH = 500;

    private final NotificationRepository notificationRepository;
    private final ObjectMapper objectMapper;

    /**
     * Persist a {@link NotificationEntity} audit row reflecting the outcome of
     * a single dispatch (or a final outcome after all in-process retries).
     *
     * <p>Behaviour:
     * <ul>
     *   <li>{@code orderUuid} is extracted from the typed payload —
     *       {@link ShippingConfirmationPayload} or {@link OrderConfirmationPayload}.
     *       When neither is present the column is {@code null} (nullable — persisting
     *       a partial audit row is preferable to losing it entirely).</li>
     *   <li>{@code lastAttemptAt} is always set to {@link LocalDateTime#now()}.</li>
     *   <li>{@code sentAt} is set iff {@code status == SENT}.</li>
     *   <li>On failure, one entry is appended to {@code errorHistory} (see
     *       {@link #appendErrorEntry}); untouched on success.</li>
     *   <li>The {@link NotificationRedrivePayload} snapshot is JSON-serialized
     *       into the {@code payload} column. If serialization itself throws,
     *       a WARN is logged and the row is persisted with {@code payload=null}.</li>
     * </ul>
     *
     * @param context     the dispatch context that drove the attempt — must
     *                    not be null
     * @param status      the outcome to record
     * @param retryCount  the number of <em>failed</em> attempts so far (0 if
     *                    the very first attempt succeeded)
     * @param failure     the terminal failure that caused {@code FAILED} /
     *                    {@code PENDING_RETRY}, or {@code null} on success
     * @return the persisted entity (with id populated)
     */
    public NotificationEntity recordOutcome(
            final NotificationContext<?> context,
            final NotificationStatus status,
            final int retryCount,
            @Nullable final Throwable failure) {

        final UserContactDto user = context.getUser();
        final UUID orderUuid = extractOrderUuid(context);
        final String serializedPayload = serializeRedrivePayload(context);
        final LocalDateTime now = LocalDateTime.now();

        final NotificationEntity entity = NotificationEntity.builder()
                .orderUuid(orderUuid)
                .notificationType(context.getNotificationType())
                // Prefer the channel from the context (the listener may have
                // overridden it). Fall back to the user's default to keep the
                // column non-null even if a context arrives malformed.
                .communicationChannel(context.getCommunicationChanel() != null
                        ? context.getCommunicationChanel()
                        : (user != null ? user.getDefaultCommunicationChanel() : null))
                .status(status)
                .recipient(user != null ? user.getEmail() : null)
                .retryCount(retryCount)
                .lastAttemptAt(now)
                .sentAt(status == NotificationStatus.SENT ? now : null)
                .errorHistory(appendErrorEntry(new ArrayList<>(), failure))
                .payload(serializedPayload)
                .build();

        return notificationRepository.save(entity);
    }

    /**
     * Updates an EXISTING audit row in place instead of inserting a new one — used by the
     * redrive tasklet so a sustained outage bumps the SAME row's {@code retryCount} across ticks
     * instead of inserting a fresh row that would itself become independently redrivable (a prior
     * design forked an unbounded number of parallel redrive lineages for a single notification
     * during a long outage, risking duplicate sends once the outage cleared). On failure, a new
     * entry is appended to {@code errorHistory} rather than overwriting it — see
     * {@link #appendErrorEntry} — so the full failure history survives across redrive ticks.
     *
     * @param existing   the row to update, as loaded by the redrive tasklet — must not be null
     * @param status     the outcome of this attempt
     * @param retryCount the new cumulative retry count to persist
     * @param failure    the failure that caused {@code PENDING_RETRY} / {@code FAILED}, or
     *                   {@code null} on success
     * @return the persisted (same) entity
     */
    public NotificationEntity updateOutcome(
            final NotificationEntity existing,
            final NotificationStatus status,
            final int retryCount,
            @Nullable final Throwable failure) {

        final LocalDateTime now = LocalDateTime.now();

        existing.setStatus(status);
        existing.setRetryCount(retryCount);
        existing.setLastAttemptAt(now);
        existing.setSentAt(status == NotificationStatus.SENT ? now : null);
        existing.setErrorHistory(appendErrorEntry(existing.getErrorHistory(), failure));
        // payload column untouched — it already holds the redrive snapshot from the original
        // insert, still valid for a further redrive if this attempt fails again.

        return notificationRepository.save(existing);
    }

    private static UUID extractOrderUuid(final NotificationContext<?> context) {
        if (context.getPayload() instanceof ShippingConfirmationPayload shipping) {
            return shipping.getOrderUuid();
        }
        if (context.getPayload() instanceof OrderConfirmationPayload order) {
            return order.getOrderUuid();
        }
        if (context.getPayload() instanceof DeliveryConfirmationPayload delivery) {
            return delivery.getOrderUuid();
        }
        if (context.getPayload() instanceof ReturnNotificationPayload returnPayload) {
            return returnPayload.getOrderUuid();
        }
        return null;
    }

    /**
     * Serialize the redrive snapshot, never throwing back to the caller.
     * A null return means "we lost the redrive trace for this row" — the
     * audit row will still be persisted.
     */
    private String serializeRedrivePayload(final NotificationContext<?> context) {
        try {
            final NotificationRedrivePayload snapshot = NotificationRedrivePayload.from(context);
            return snapshot == null ? null : objectMapper.writeValueAsString(snapshot);
        } catch (Exception e) {
            // Defensive: a Jackson serialization failure (e.g. an
            // unrecognized polymorphic subtype, a Hibernate proxy
            // sneaking into the payload graph) MUST NOT cascade and prevent
            // the audit row from being written. Log loudly so the failure
            // is visible to ops and move on.
            log.warn("Failed to serialize NotificationRedrivePayload for type={} channel={}; persisting row with payload=null",
                    context.getNotificationType(),
                    context.getCommunicationChanel(),
                    e);
            return null;
        }
    }

    /**
     * Appends one formatted entry to {@code history} for {@code failure}, or returns
     * {@code history} unchanged on success ({@code failure == null}) — a notification that
     * eventually sends keeps the record of how many times it failed first, for debugging.
     *
     * <p>Entry format: {@code [RETRY_<n>_FAILED_AT:<timestamp>]: <message>}. {@code <n>} is simply
     * "how many entries already exist, plus one" — self-contained, no need to thread the
     * in-process attempt budget through from the caller. Returns a NEW list (never mutates
     * {@code history} in place) so a caller assigning the result back via a setter reliably
     * triggers Hibernate's dirty-checking for the {@code @Type(JsonType.class)} column.
     */
    private static List<String> appendErrorEntry(@Nullable final List<String> history, @Nullable final Throwable failure) {
        if (failure == null) {
            return history;
        }
        final List<String> updated = history == null ? new ArrayList<>() : new ArrayList<>(history);
        final int attemptNumber = updated.size() + 1;
        final String message = truncate(failure.getMessage());
        updated.add("[RETRY_%d_FAILED_AT:%s]: %s".formatted(attemptNumber, LocalDateTime.now(), message));
        return updated;
    }

    private static String truncate(@Nullable final String message) {
        if (message == null) {
            return "(no message)";
        }
        return message.length() <= ERROR_ENTRY_MAX_LENGTH
                ? message
                : message.substring(0, ERROR_ENTRY_MAX_LENGTH);
    }
}
