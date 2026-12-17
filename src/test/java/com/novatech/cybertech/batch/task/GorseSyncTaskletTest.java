package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.batch.base.BaseTasklet;
import com.novatech.cybertech.clients.GorseClient;
import com.novatech.cybertech.dto.request.gorse.GorseFeedbackDto;
import com.novatech.cybertech.dto.request.gorse.GorseItemDto;
import com.novatech.cybertech.dto.request.gorse.GorseUserDto;
import com.novatech.cybertech.entities.ProductEntity;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.entities.document.UserEvent;
import com.novatech.cybertech.entities.enums.GorseSyncPhase;
import com.novatech.cybertech.entities.enums.UserEventType;
import com.novatech.cybertech.fixtures.builders.ProductEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.mappers.gorse.GorseMapper;
import com.novatech.cybertech.repositories.ProductRepository;
import com.novatech.cybertech.repositories.UserEventRepository;
import com.novatech.cybertech.repositories.UserRepository;
import com.novatech.cybertech.services.core.GorseSyncWatermarkService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link GorseSyncTasklet}. Mirrors the mocking style of
 * {@code CleanUpExpiredStockReservationsTaskletTest} — mappers are {@code @Mock}ed here (real
 * mapping logic is covered separately by {@code GorseMapperTest}).
 */
@ExtendWith(MockitoExtension.class)
class GorseSyncTaskletTest {

    private static final int PAGE_SIZE = 2;
    private static final long OVERLAP_SECONDS = 60;
    private static final LocalDateTime WATERMARK = LocalDateTime.of(2026, 11, 30, 10, 0, 0);
    private static final LocalDateTime FULL_SYNC_START = LocalDateTime.of(1970, 1, 1, 0, 0);
    private static final Pageable FIRST_PAGE = PageRequest.of(0, PAGE_SIZE);

    @Mock
    private ProductRepository productRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserEventRepository userEventRepository;

    @Mock
    private GorseClient gorseClient;

    @Mock
    private GorseMapper gorseMapper;

    @Mock
    private GorseSyncWatermarkService watermarkService;

    @InjectMocks
    private GorseSyncTasklet tasklet;

    private StepContribution stepContribution;
    private BaseTasklet.StepArguments stepArguments;

    @BeforeEach
    void setUp() {
        final JobInstance jobInstance = new JobInstance(1L, "GORSE_SYNC");
        final JobExecution jobExecution = new JobExecution(1L, jobInstance, new JobParameters());
        final StepExecution stepExecution = new StepExecution("gorseSyncStep", jobExecution);
        stepContribution = new StepContribution(stepExecution);
        stepArguments = new BaseTasklet.StepArguments(
                "GORSE_SYNC",
                LocalDateTime.now(),
                new JobParameters(),
                stepExecution
        );
        ReflectionTestUtils.setField(tasklet, "pageSize", PAGE_SIZE);
        ReflectionTestUtils.setField(tasklet, "watermarkOverlapSeconds", OVERLAP_SECONDS);
        ReflectionTestUtils.setField(tasklet, "lookbackMinutes", 20);

        lenient().when(watermarkService.getWatermark(any(GorseSyncPhase.class))).thenReturn(Optional.empty());
        lenient().when(productRepository.findByUpdatedAtAfterCursor(any(), any(), any())).thenReturn(Collections.emptyList());
        lenient().when(userRepository.findByUpdatedAtAfterCursor(any(), any(), any())).thenReturn(Collections.emptyList());
        lenient().when(userEventRepository.findByTimestampBetween(any(Instant.class), any(Instant.class)))
                .thenReturn(Collections.emptyList());
        lenient().when(gorseMapper.toItemDto(any(ProductEntity.class)))
                .thenAnswer(inv -> itemDto(inv.getArgument(0)));
        lenient().when(gorseMapper.toUserDto(any(UserEntity.class)))
                .thenAnswer(inv -> userDto(inv.getArgument(0)));
    }

    private static ProductEntity product(final long id, final LocalDateTime updatedAt) {
        return ProductEntityBuilder.aValidProductBuilder().id(id).uuid(UUID.randomUUID()).updatedAt(updatedAt).build();
    }

    private static UserEntity user(final long id, final LocalDateTime updatedAt) {
        return UserEntityBuilder.aValidUserBuilder().id(id).keycloakId("kc-" + id).updatedAt(updatedAt).build();
    }

    private static GorseItemDto itemDto(final ProductEntity product) {
        return GorseItemDto.builder().itemId(product.getUuid().toString()).build();
    }

    private static GorseUserDto userDto(final UserEntity user) {
        return GorseUserDto.builder().userId(user.getKeycloakId()).build();
    }

    private static List<GorseItemDto> itemDtos(final ProductEntity... products) {
        return Arrays.stream(products).map(GorseSyncTaskletTest::itemDto).toList();
    }

    private UserEvent eventWithProduct(final String productId) {
        return UserEvent.builder()
                .userId("keycloak-user")
                .sessionId("session-1")
                .eventType(UserEventType.VIEW)
                .productId(productId)
                .timestamp(Instant.now())
                .build();
    }

    @Nested
    @DisplayName("Empty repositories")
    class EmptyRepositories {

        @Test
        @DisplayName("no products/users/events → GorseClient is never called, no watermark saved, COMPLETED reported")
        void allEmpty_noClientCalls() throws Exception {
            final RepeatStatus status = tasklet.execute(stepContribution, stepArguments);

            verify(gorseClient, never()).upsertItems(anyList());
            verify(gorseClient, never()).upsertUsers(anyList());
            verify(gorseClient, never()).upsertFeedback(anyList());
            verify(watermarkService, never()).saveWatermark(any(), any());
            assertThat(status).isEqualTo(RepeatStatus.FINISHED);
            assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
        }
    }

    @Nested
    @DisplayName("Incremental items and users")
    class Incremental {

        @Test
        @DisplayName("first run (no watermark) → full sync from the start, watermark set to the last row sent")
        void firstRun_fullSync() throws Exception {
            final ProductEntity product = product(7L, WATERMARK);
            when(productRepository.findByUpdatedAtAfterCursor(FULL_SYNC_START, 0L, FIRST_PAGE)).thenReturn(List.of(product));

            tasklet.execute(stepContribution, stepArguments);

            verify(gorseClient).upsertItems(itemDtos(product));
            verify(watermarkService).saveWatermark(GorseSyncPhase.ITEMS, WATERMARK);
            // A short page is the last one: no second query.
            verify(productRepository).findByUpdatedAtAfterCursor(any(), any(), any());
        }

        @Test
        @DisplayName("watermark present → reads from watermark minus the overlap, moves it forward")
        void incrementalRun_readsFromWatermarkMinusOverlap() throws Exception {
            final LocalDateTime newer = WATERMARK.plusMinutes(5);
            final ProductEntity product = product(3L, newer);
            when(watermarkService.getWatermark(GorseSyncPhase.ITEMS)).thenReturn(Optional.of(WATERMARK));
            when(productRepository.findByUpdatedAtAfterCursor(WATERMARK.minusSeconds(OVERLAP_SECONDS), 0L, FIRST_PAGE))
                    .thenReturn(List.of(product));

            tasklet.execute(stepContribution, stepArguments);

            verify(gorseClient).upsertItems(itemDtos(product));
            verify(watermarkService).saveWatermark(GorseSyncPhase.ITEMS, newer);
        }

        @Test
        @DisplayName("only rows of the overlap window resent → the watermark never moves backwards")
        void overlapOnly_watermarkNotMovedBack() throws Exception {
            final ProductEntity product = product(3L, WATERMARK.minusSeconds(10));
            when(watermarkService.getWatermark(GorseSyncPhase.ITEMS)).thenReturn(Optional.of(WATERMARK));
            when(productRepository.findByUpdatedAtAfterCursor(any(), any(), any())).thenReturn(List.of(product));

            tasklet.execute(stepContribution, stepArguments);

            verify(gorseClient).upsertItems(itemDtos(product));
            verify(watermarkService, never()).saveWatermark(any(), any());
        }

        @Test
        @DisplayName("several pages → one upsert per page, next page read after the last row (updatedAt, id), watermark per page")
        void multiPage() throws Exception {
            final LocalDateTime t1 = WATERMARK.plusSeconds(1);
            final LocalDateTime t2 = WATERMARK.plusSeconds(2);
            final ProductEntity p1 = product(1L, t1);
            final ProductEntity p2 = product(2L, t1);
            final ProductEntity p3 = product(5L, t2);
            when(productRepository.findByUpdatedAtAfterCursor(FULL_SYNC_START, 0L, FIRST_PAGE)).thenReturn(List.of(p1, p2));
            when(productRepository.findByUpdatedAtAfterCursor(t1, 2L, FIRST_PAGE)).thenReturn(List.of(p3));

            tasklet.execute(stepContribution, stepArguments);

            final InOrder inOrder = inOrder(gorseClient, watermarkService);
            inOrder.verify(gorseClient).upsertItems(itemDtos(p1, p2));
            inOrder.verify(watermarkService).saveWatermark(GorseSyncPhase.ITEMS, t1);
            inOrder.verify(gorseClient).upsertItems(itemDtos(p3));
            inOrder.verify(watermarkService).saveWatermark(GorseSyncPhase.ITEMS, t2);
        }

        @Test
        @DisplayName("a full last page → one more (empty) read after its last row, then stop")
        void fullLastPage_oneMoreEmptyRead() throws Exception {
            final ProductEntity p1 = product(1L, WATERMARK);
            final ProductEntity p2 = product(2L, WATERMARK);
            when(productRepository.findByUpdatedAtAfterCursor(FULL_SYNC_START, 0L, FIRST_PAGE)).thenReturn(List.of(p1, p2));

            tasklet.execute(stepContribution, stepArguments);

            verify(gorseClient).upsertItems(itemDtos(p1, p2));
            verify(productRepository).findByUpdatedAtAfterCursor(WATERMARK, 2L, FIRST_PAGE);
            verify(watermarkService).saveWatermark(GorseSyncPhase.ITEMS, WATERMARK);
        }

        @Test
        @DisplayName("Gorse rejects the second page → first page's watermark kept, second never saved, run still COMPLETED")
        void gorseFailure_keepsWatermark() throws Exception {
            final LocalDateTime t1 = WATERMARK.plusSeconds(1);
            final LocalDateTime t2 = WATERMARK.plusSeconds(2);
            final ProductEntity p1 = product(1L, t1);
            final ProductEntity p2 = product(2L, t1);
            final ProductEntity p3 = product(3L, t2);
            when(productRepository.findByUpdatedAtAfterCursor(FULL_SYNC_START, 0L, FIRST_PAGE)).thenReturn(List.of(p1, p2));
            when(productRepository.findByUpdatedAtAfterCursor(t1, 2L, FIRST_PAGE)).thenReturn(List.of(p3));
            doNothing().doThrow(new RuntimeException("Gorse down")).when(gorseClient).upsertItems(anyList());

            final RepeatStatus status = tasklet.execute(stepContribution, stepArguments);

            verify(watermarkService).saveWatermark(GorseSyncPhase.ITEMS, t1);
            verify(watermarkService, never()).saveWatermark(GorseSyncPhase.ITEMS, t2);
            assertThat(status).isEqualTo(RepeatStatus.FINISHED);
            assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
        }

        @Test
        @DisplayName("Gorse rejects the only page → watermark untouched")
        void gorseFailureOnFirstPage_noWatermark() throws Exception {
            when(watermarkService.getWatermark(GorseSyncPhase.ITEMS)).thenReturn(Optional.of(WATERMARK));
            when(productRepository.findByUpdatedAtAfterCursor(any(), any(), any())).thenReturn(List.of(product(1L, WATERMARK.plusMinutes(1))));
            doThrow(new RuntimeException("Gorse down")).when(gorseClient).upsertItems(anyList());

            tasklet.execute(stepContribution, stepArguments);

            verify(watermarkService, never()).saveWatermark(any(), any());
        }

        @Test
        @DisplayName("empty delta → Gorse not called, watermark untouched")
        void emptyDelta_noGorseCall() throws Exception {
            when(watermarkService.getWatermark(GorseSyncPhase.ITEMS)).thenReturn(Optional.of(WATERMARK));
            when(watermarkService.getWatermark(GorseSyncPhase.USERS)).thenReturn(Optional.of(WATERMARK));

            tasklet.execute(stepContribution, stepArguments);

            verify(gorseClient, never()).upsertItems(anyList());
            verify(gorseClient, never()).upsertUsers(anyList());
            verify(watermarkService, never()).saveWatermark(any(), any());
        }

        @Test
        @DisplayName("users changed → mapped and pushed via upsertUsers, USERS watermark saved")
        void syncsUsers() throws Exception {
            final UserEntity user = user(4L, WATERMARK);
            when(userRepository.findByUpdatedAtAfterCursor(FULL_SYNC_START, 0L, FIRST_PAGE)).thenReturn(List.of(user));

            tasklet.execute(stepContribution, stepArguments);

            verify(gorseClient).upsertUsers(List.of(userDto(user)));
            verify(watermarkService).saveWatermark(GorseSyncPhase.USERS, WATERMARK);
        }
    }

    @Nested
    @DisplayName("Feedback")
    class Feedback {

        @Test
        @DisplayName("events with a productId → mapped and pushed via upsertFeedback")
        void syncsFeedback() throws Exception {
            final UserEvent event = eventWithProduct("product-1");
            final GorseFeedbackDto feedbackDto = GorseFeedbackDto.builder().itemId("product-1").build();
            when(userEventRepository.findByTimestampBetween(any(Instant.class), any(Instant.class)))
                    .thenReturn(List.of(event));
            when(gorseMapper.toFeedbackDto(event)).thenReturn(feedbackDto);

            tasklet.execute(stepContribution, stepArguments);

            verify(gorseClient).upsertFeedback(List.of(feedbackDto));
        }

        @Test
        @DisplayName("events without a productId are filtered out before mapping")
        void filtersEventsWithoutProductId() throws Exception {
            final UserEvent eventWithoutProduct = eventWithProduct(null);
            final UserEvent eventWithBlankProduct = eventWithProduct("  ");
            when(userEventRepository.findByTimestampBetween(any(Instant.class), any(Instant.class)))
                    .thenReturn(List.of(eventWithoutProduct, eventWithBlankProduct));

            tasklet.execute(stepContribution, stepArguments);

            verify(gorseMapper, never()).toFeedbackDto(any(UserEvent.class));
            verify(gorseClient, never()).upsertFeedback(anyList());
        }
    }

    @Nested
    @DisplayName("Phase isolation — a failure in one phase does not block the others")
    class PhaseIsolation {

        @Test
        @DisplayName("item read failure still lets users and feedback sync run, and COMPLETED is still reported")
        void itemFailureDoesNotBlockUsersOrFeedback() throws Exception {
            when(productRepository.findByUpdatedAtAfterCursor(any(), any(), any())).thenThrow(new RuntimeException("DB down"));
            when(userRepository.findByUpdatedAtAfterCursor(any(), any(), any())).thenReturn(List.of(user(1L, WATERMARK)));

            final RepeatStatus status = tasklet.execute(stepContribution, stepArguments);

            verify(gorseClient, never()).upsertItems(anyList());
            verify(gorseClient).upsertUsers(anyList());
            verify(userEventRepository).findByTimestampBetween(any(Instant.class), any(Instant.class));
            assertThat(status).isEqualTo(RepeatStatus.FINISHED);
            assertThat(stepContribution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
        }

        @Test
        @DisplayName("watermark store down for items → items skipped, users still synced")
        void watermarkStoreFailure_isolated() throws Exception {
            when(watermarkService.getWatermark(GorseSyncPhase.ITEMS)).thenThrow(new RuntimeException("Redis down"));
            when(userRepository.findByUpdatedAtAfterCursor(any(), any(), any())).thenReturn(List.of(user(1L, WATERMARK)));

            tasklet.execute(stepContribution, stepArguments);

            verify(productRepository, never()).findByUpdatedAtAfterCursor(any(), any(), any());
            verify(gorseClient).upsertUsers(anyList());
        }

        @Test
        @DisplayName("feedback read failure is swallowed, the run still finishes")
        void feedbackFailureSwallowed() throws Exception {
            when(userEventRepository.findByTimestampBetween(any(Instant.class), any(Instant.class)))
                    .thenThrow(new RuntimeException("Mongo down"));

            assertThat(tasklet.execute(stepContribution, stepArguments)).isEqualTo(RepeatStatus.FINISHED);
        }
    }
}
