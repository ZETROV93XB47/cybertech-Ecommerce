package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.clients.GorseClient;
import com.novatech.cybertech.dto.request.gorse.GorseFeedbackDto;
import com.novatech.cybertech.dto.request.gorse.GorseItemDto;
import com.novatech.cybertech.dto.request.gorse.GorseUserDto;
import com.novatech.cybertech.entities.BaseEntity;
import com.novatech.cybertech.entities.document.UserEvent;
import com.novatech.cybertech.entities.enums.GorseSyncPhase;
import com.novatech.cybertech.mappers.gorse.GorseMapper;
import com.novatech.cybertech.repositories.ProductRepository;
import com.novatech.cybertech.repositories.UserEventRepository;
import com.novatech.cybertech.repositories.UserRepository;
import com.novatech.cybertech.services.core.GorseSyncWatermarkService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Pushes the product catalog, the user base, and recent behavioral feedback ({@link UserEvent})
 * to Gorse so its offline recommenders have data to train on. Phase 1 of the Gorse integration:
 * ingestion only — reading Gorse's precomputed recommendations back (home page, email digest)
 * is a separate, later phase.
 *
 * <p>The three phases below are intentionally isolated by their own try/catch: a failure syncing
 * items must not prevent users or feedback from syncing in the same run, and vice-versa. This
 * mirrors the per-item try/catch already used in
 * {@link CancelAllPendingOrdersByTimeTasklet#execute}.
 *
 * <p>Feedback uses a sliding lookback window ({@code lookbackMinutes}, wider than the cron
 * interval as a safety margin) instead of a durable watermark: Gorse feedback is idempotent on
 * {@code (FeedbackType, UserId, ItemId)}, so re-sending the overlap between two runs is harmless.
 *
 * <p>Items and users are incremental: only the rows whose {@code updatedAt} (JPA auditing, never
 * null) is after the phase's watermark ({@link GorseSyncWatermarkService}) are read, by keyset
 * pages of {@code page-size} ordered by {@code (updatedAt, id)}, one Gorse upsert per page. The
 * watermark moves to the last row of a page only once Gorse accepted it: a failure leaves it as is
 * and the next run resends from there. Each run restarts {@code watermark-overlap-seconds} before
 * the watermark: {@code updatedAt} is set at flush time, so a transaction that commits after this
 * job read past its timestamp (or a row updated in the same second, the column has no fraction of
 * second) would otherwise be missed for good. Resending that window is harmless (idempotent
 * upserts). No watermark (first run, Redis flushed) means a full sync, paged the same way.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GorseSyncTasklet extends BaseTasklet {

    /** Cursor of a full sync: before any row (no watermark yet). */
    private static final LocalDateTime FULL_SYNC_START = LocalDateTime.of(1970, 1, 1, 0, 0);
    private static final Long FULL_SYNC_START_ID = 0L;

    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final UserEventRepository userEventRepository;
    private final GorseClient gorseClient;
    private final GorseMapper gorseMapper;
    private final GorseSyncWatermarkService gorseSyncWatermarkService;

    @Value("${cybertech.gorse.sync.job.lookback-minutes:20}")
    private int lookbackMinutes;

    @Value("${cybertech.gorse.sync.job.page-size:500}")
    private int pageSize;

    @Value("${cybertech.gorse.sync.job.watermark-overlap-seconds:60}")
    private long watermarkOverlapSeconds;

    @Override
    @Transactional(readOnly = true)
    public RepeatStatus execute(final StepContribution stepContribution, final StepArguments stepArguments) {
        log.info("Starting GorseSyncTasklet");

        syncItems();
        syncUsers();
        syncFeedback();

        stepContribution.setExitStatus(ExitStatus.COMPLETED);
        log.info("GorseSyncTasklet finished");
        return RepeatStatus.FINISHED;
    }

    private void syncItems() {
        syncIncrementally(GorseSyncPhase.ITEMS, productRepository::findByUpdatedAtAfterCursor,
                gorseMapper::toItemDto, gorseClient::upsertItems);
    }

    private void syncUsers() {
        syncIncrementally(GorseSyncPhase.USERS, userRepository::findByUpdatedAtAfterCursor,
                gorseMapper::toUserDto, gorseClient::upsertUsers);
    }

    /**
     * Sends the rows updated since the phase's watermark (minus the overlap), page by page, and
     * moves the watermark after each accepted page. Never moves it backwards: the overlap window
     * re-reads rows older than the saved watermark.
     */
    private <E extends BaseEntity<Long>, D> void syncIncrementally(final GorseSyncPhase phase,
                                                                   final CursorPageReader<E> reader,
                                                                   final Function<E, D> toDto,
                                                                   final Consumer<List<D>> upsert) {
        try {
            final Optional<LocalDateTime> savedWatermark = gorseSyncWatermarkService.getWatermark(phase);
            LocalDateTime watermark = savedWatermark.orElse(null);
            LocalDateTime cursorUpdatedAt = savedWatermark.map(w -> w.minusSeconds(watermarkOverlapSeconds)).orElse(FULL_SYNC_START);
            Long cursorId = FULL_SYNC_START_ID;
            final Pageable firstPage = PageRequest.of(0, pageSize);
            int sent = 0;

            List<E> page = reader.read(cursorUpdatedAt, cursorId, firstPage);
            while (!page.isEmpty()) {
                upsert.accept(page.stream().map(toDto).toList());
                sent += page.size();

                final E last = page.getLast();
                if (watermark == null || last.getUpdatedAt().isAfter(watermark)) {
                    watermark = last.getUpdatedAt();
                    gorseSyncWatermarkService.saveWatermark(phase, watermark);
                }
                if (page.size() < pageSize) {
                    break;
                }
                cursorUpdatedAt = last.getUpdatedAt();
                cursorId = last.getId();
                page = reader.read(cursorUpdatedAt, cursorId, firstPage);
            }
            log.info("Gorse {} sync: {} row(s) sent ({}), watermark {}", phase.getKey(), sent,
                    savedWatermark.isPresent() ? "incremental" : "full", watermark);
        } catch (Exception e) {
            log.error("Failed to sync {} to Gorse — will retry on the next scheduled run", phase.getKey(), e);
        }
    }

    private void syncFeedback() {
        try {
            final Instant windowEnd = Instant.now();
            final Instant windowStart = windowEnd.minus(Duration.ofMinutes(lookbackMinutes));

            final List<UserEvent> events = userEventRepository.findByTimestampBetween(windowStart, windowEnd);
            final List<GorseFeedbackDto> feedback = events.stream()
                    // Some event types (SEARCH_QUERY, BOUNCE, HOVER, ...) carry no productId —
                    // Gorse feedback requires both UserId and ItemId, so they're not eligible.
                    .filter(event -> event.getProductId() != null && !event.getProductId().isBlank())
                    .map(gorseMapper::toFeedbackDto)
                    .toList();

            if (feedback.isEmpty()) {
                return;
            }
            gorseClient.upsertFeedback(feedback);
        } catch (Exception e) {
            log.error("Failed to sync feedback to Gorse — will retry on the next scheduled run", e);
        }
    }

    /** One keyset page of the rows updated after the cursor ({@code updatedAt}, {@code id}). */
    @FunctionalInterface
    private interface CursorPageReader<E> {
        List<E> read(LocalDateTime cursorUpdatedAt, Long cursorId, Pageable pageable);
    }
}
