package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.response.storecredit.StoreCreditSummaryResponseDto;
import com.novatech.cybertech.dto.response.storecredit.StoreCreditTransactionResponseDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.StoreCreditTransactionEntity;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.entities.enums.RefundMethod;
import com.novatech.cybertech.entities.enums.StoreCreditTransactionType;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.mappers.entity.StoreCreditTransactionMapper;
import com.novatech.cybertech.repositories.StoreCreditTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static java.time.temporal.ChronoUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("StoreCreditServiceImp — store credit earned by returns")
class StoreCreditServiceImpTest {

    private static final String KEYCLOAK_ID = "kc-owner";
    private static final Duration VALIDITY = Duration.ofDays(365);

    @Mock private StoreCreditTransactionRepository repository;
    @Mock private StoreCreditTransactionMapper mapper;

    private StoreCreditServiceImp service;

    @BeforeEach
    void setUp() {
        service = new StoreCreditServiceImp(repository, mapper);
        ReflectionTestUtils.setField(service, "validity", VALIDITY);
    }

    private static StoreCreditTransactionEntity lot(final String remaining, final LocalDateTime expiresAt) {
        return StoreCreditTransactionEntity.builder().type(StoreCreditTransactionType.CREDIT).amount(new BigDecimal(remaining))
                .remainingAmount(new BigDecimal(remaining)).expiresAt(expiresAt).build();
    }

    @Nested
    @DisplayName("creditForReturn")
    class Credit {

        private final UserEntity user = UserEntityBuilder.aValidUser();
        private final ReturnRequestEntity returnRequest = ReturnRequestEntity.builder().id(3L).uuid(UUID.randomUUID()).user(user)
                .refundMethod(RefundMethod.STORE_CREDIT).refundAmount(new BigDecimal("519.00")).creditNoteNumber("AV-2026-000007").build();

        @Test
        @DisplayName("a CREDIT lot of the refund, valid 12 months, linked to the return and its credit note")
        void credits() {
            when(repository.findByReturnRequest_Id(3L)).thenReturn(Optional.empty());
            when(repository.save(any(StoreCreditTransactionEntity.class))).thenAnswer(call -> call.getArgument(0));

            final StoreCreditTransactionEntity lot = service.creditForReturn(returnRequest).orElseThrow();

            assertThat(lot.getType()).isEqualTo(StoreCreditTransactionType.CREDIT);
            assertThat(lot.getUser()).isSameAs(user);
            assertThat(lot.getReturnRequest()).isSameAs(returnRequest);
            assertThat(lot.getAmount()).isEqualByComparingTo("519.00");
            assertThat(lot.getRemainingAmount()).isEqualByComparingTo("519.00");
            assertThat(lot.getOccurredAt()).isCloseTo(LocalDateTime.now(), within(5, SECONDS));
            assertThat(lot.getExpiresAt()).isEqualTo(lot.getOccurredAt().plus(VALIDITY));
            assertThat(lot.getDescription()).contains("AV-2026-000007");
        }

        @Test
        @DisplayName("order paid in part by store credit: only the part not given back to it is credited (lot C2b)")
        void withoutThePartGivenBack() {
            returnRequest.setStoreCreditRestoredAmount(new BigDecimal("300.00"));
            when(repository.findByReturnRequest_Id(3L)).thenReturn(Optional.empty());
            when(repository.save(any(StoreCreditTransactionEntity.class))).thenAnswer(call -> call.getArgument(0));

            final StoreCreditTransactionEntity lot = service.creditForReturn(returnRequest).orElseThrow();

            assertThat(lot.getAmount()).isEqualByComparingTo("219.00");
            assertThat(lot.getRemainingAmount()).isEqualByComparingTo("219.00");
        }

        @Test
        @DisplayName("return already credited: its lot, nothing written")
        void idempotent() {
            final StoreCreditTransactionEntity existing = lot("519.00", LocalDateTime.now().plusDays(10));
            when(repository.findByReturnRequest_Id(3L)).thenReturn(Optional.of(existing));

            assertThat(service.creditForReturn(returnRequest)).containsSame(existing);
            verify(repository, never()).save(any());
        }

        @Test
        @DisplayName("nothing left paid (zero refund): no lot")
        void zeroRefund() {
            returnRequest.setRefundAmount(BigDecimal.ZERO);
            when(repository.findByReturnRequest_Id(3L)).thenReturn(Optional.empty());

            assertThat(service.creditForReturn(returnRequest)).isEmpty();
            verify(repository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("getMySummary / getMyHistory")
    class Read {

        @Test
        @DisplayName("balance, and the lots expiring the same day as the first one added up")
        void summary() {
            final LocalDateTime first = LocalDateTime.now().plusDays(30);
            when(repository.balanceOf(KEYCLOAK_ID)).thenReturn(new BigDecimal("150.00"));
            when(repository.findLiveLots(any(), any())).thenReturn(List.of(lot("20.00", first), lot("30.00", first.plusHours(1).withHour(first.getHour())),
                    lot("100.00", first.plusDays(40))));

            final StoreCreditSummaryResponseDto summary = service.getMySummary(KEYCLOAK_ID);

            assertThat(summary.balance()).isEqualByComparingTo("150.00");
            assertThat(summary.currency()).isEqualTo("EUR");
            assertThat(summary.nextExpiringAmount()).isEqualByComparingTo("50.00");
            assertThat(summary.nextExpiryAt()).isEqualTo(first);
        }

        @Test
        @DisplayName("never got store credit: balance 0, no expiry")
        void empty() {
            when(repository.balanceOf(KEYCLOAK_ID)).thenReturn(BigDecimal.ZERO);
            when(repository.findLiveLots(any(), any())).thenReturn(List.of());

            final StoreCreditSummaryResponseDto summary = service.getMySummary(KEYCLOAK_ID);

            assertThat(summary.balance()).isEqualByComparingTo("0");
            assertThat(summary.nextExpiringAmount()).isNull();
            assertThat(summary.nextExpiryAt()).isNull();
        }

        @Test
        @DisplayName("history maps the caller's page")
        void history() {
            final Pageable page = PageRequest.of(0, 20);
            final StoreCreditTransactionEntity lot = lot("10.00", LocalDateTime.now());
            final StoreCreditTransactionResponseDto dto = StoreCreditTransactionResponseDto.builder().amount(BigDecimal.TEN).build();
            when(repository.findByUser_KeycloakId(KEYCLOAK_ID, page)).thenReturn(new PageImpl<>(List.of(lot)));
            when(mapper.toResponseDto(lot)).thenReturn(dto);

            assertThat(service.getMyHistory(KEYCLOAK_ID, page).getContent()).containsExactly(dto);
        }
    }

    @Nested
    @DisplayName("expireLot")
    class Expire {

        private final LocalDateTime now = LocalDateTime.now();

        @Test
        @DisplayName("past its expiry: rest set to 0, EXPIRE row of minus the rest")
        void expires() {
            final StoreCreditTransactionEntity lot = lot("42.50", now.minusMinutes(1));
            ReflectionTestUtils.setField(lot, "id", 8L);
            when(repository.lockById(8L)).thenReturn(Optional.of(lot));

            assertThat(service.expireLot(8L, now)).isEqualByComparingTo("42.50");

            assertThat(lot.getRemainingAmount()).isEqualByComparingTo("0");
            final ArgumentCaptor<StoreCreditTransactionEntity> saved = ArgumentCaptor.forClass(StoreCreditTransactionEntity.class);
            verify(repository, times(2)).save(saved.capture());
            assertThat(saved.getAllValues().getLast()).satisfies(expiry -> {
                assertThat(expiry.getType()).isEqualTo(StoreCreditTransactionType.EXPIRE);
                assertThat(expiry.getAmount()).isEqualByComparingTo("-42.50");
                assertThat(expiry.getLotId()).isEqualTo(8L);
                assertThat(expiry.getOccurredAt()).isEqualTo(now);
            });
        }

        @Test
        @DisplayName("not due, already spent or unknown: nothing")
        void notDue() {
            when(repository.lockById(1L)).thenReturn(Optional.of(lot("10.00", now.plusDays(1))));
            when(repository.lockById(2L)).thenReturn(Optional.of(lot("0.00", now.minusDays(1))));
            when(repository.lockById(3L)).thenReturn(Optional.empty());

            assertThat(service.expireLot(1L, now)).isEqualByComparingTo("0");
            assertThat(service.expireLot(2L, now)).isEqualByComparingTo("0");
            assertThat(service.expireLot(3L, now)).isEqualByComparingTo("0");
            verify(repository, never()).save(any());
        }
    }

    private static StoreCreditTransactionEntity lot(final long id, final String remaining, final LocalDateTime expiresAt) {
        final StoreCreditTransactionEntity lot = lot(remaining, expiresAt);
        ReflectionTestUtils.setField(lot, "id", id);
        return lot;
    }

    private static StoreCreditTransactionEntity movement(final StoreCreditTransactionType type, final long lotId, final String amount) {
        return StoreCreditTransactionEntity.builder().type(type).lotId(lotId).amount(new BigDecimal(amount)).build();
    }

    @SuppressWarnings("unchecked")
    private List<StoreCreditTransactionEntity> movementsSaved() {
        final ArgumentCaptor<List<StoreCreditTransactionEntity>> saved = ArgumentCaptor.forClass(List.class);
        verify(repository, times(2)).saveAll(saved.capture());
        return saved.getAllValues().getLast();
    }

    @Nested
    @DisplayName("availableBalance")
    class Available {

        @Test
        @DisplayName("sum of the rest of the live lots")
        void sumsLiveLots() {
            final LocalDateTime later = LocalDateTime.now().plusDays(30);
            when(repository.findLiveLots(any(), any())).thenReturn(List.of(lot("10.00", later), lot("32.50", later)));

            assertThat(service.availableBalance(KEYCLOAK_ID)).isEqualByComparingTo("42.50");
        }
    }

    @Nested
    @DisplayName("spendOnOrder")
    class Spend {

        private final UserEntity user = UserEntityBuilder.aValidUserBuilder().keycloakId(KEYCLOAK_ID).build();
        private final OrderEntity order = OrderEntity.builder().id(5L).uuid(UUID.randomUUID()).userEntity(user).build();
        private final LocalDateTime soon = LocalDateTime.now().plusDays(10);
        private final LocalDateTime later = LocalDateTime.now().plusDays(200);

        @Test
        @DisplayName("takes the lots expiring first, one USE row per lot, adds the amount to the order")
        void takesLotsExpiringFirst() {
            final StoreCreditTransactionEntity first = lot(1L, "30.00", soon);
            final StoreCreditTransactionEntity second = lot(2L, "100.00", later);
            when(repository.lockLiveLots(any(), any())).thenReturn(List.of(first, second));

            assertThat(service.spendOnOrder(order, new BigDecimal("50.00"))).isEqualByComparingTo("50.00");

            assertThat(first.getRemainingAmount()).isEqualByComparingTo("0");
            assertThat(second.getRemainingAmount()).isEqualByComparingTo("80.00");
            assertThat(order.getStoreCreditAmount()).isEqualByComparingTo("50.00");
            assertThat(movementsSaved()).extracting(StoreCreditTransactionEntity::getType, StoreCreditTransactionEntity::getLotId,
                            StoreCreditTransactionEntity::getAmount, StoreCreditTransactionEntity::getOrder)
                    .containsExactly(org.assertj.core.groups.Tuple.tuple(StoreCreditTransactionType.USE, 1L, new BigDecimal("-30.00"), order),
                            org.assertj.core.groups.Tuple.tuple(StoreCreditTransactionType.USE, 2L, new BigDecimal("-20.00"), order));
        }

        @Test
        @DisplayName("less credit than the total: everything is taken, the card pays the rest")
        void lessThanTotal() {
            when(repository.lockLiveLots(any(), any())).thenReturn(List.of(lot(1L, "30.00", soon)));

            assertThat(service.spendOnOrder(order, new BigDecimal("80.00"))).isEqualByComparingTo("30.00");
            assertThat(order.getStoreCreditAmount()).isEqualByComparingTo("30.00");
        }

        @Test
        @DisplayName("no credit, or nothing to pay: 0, nothing written")
        void nothing() {
            when(repository.lockLiveLots(any(), any())).thenReturn(List.of());

            assertThat(service.spendOnOrder(order, new BigDecimal("80.00"))).isEqualByComparingTo("0");
            assertThat(service.spendOnOrder(order, BigDecimal.ZERO)).isEqualByComparingTo("0");
            assertThat(order.getStoreCreditAmount()).isNull();
            verify(repository, never()).saveAll(any());
        }
    }

    @Nested
    @DisplayName("restoreForOrder / restoreAllForOrder")
    class Restore {

        private final OrderEntity order = OrderEntity.builder().id(5L).uuid(UUID.randomUUID()).storeCreditAmount(new BigDecimal("50.00")).build();
        private final StoreCreditTransactionEntity soon = lot(1L, "0.00", LocalDateTime.now().plusDays(10));
        private final StoreCreditTransactionEntity later = lot(2L, "80.00", LocalDateTime.now().plusDays(200));

        @BeforeEach
        void movements() {
            // Spent 30 from lot 1 and 20 from lot 2.
            when(repository.findOrderMovements(5L)).thenReturn(List.of(
                    movement(StoreCreditTransactionType.USE, 1L, "-30.00"), movement(StoreCreditTransactionType.USE, 2L, "-20.00")));
            lenient().when(repository.lockById(1L)).thenReturn(Optional.of(soon));
            lenient().when(repository.lockById(2L)).thenReturn(Optional.of(later));
        }

        @Test
        @DisplayName("partial: the lot expiring last gets it back first, keeping its expiry date")
        void partialToLatestLotFirst() {
            assertThat(service.restoreForOrder(order, new BigDecimal("25.00"))).isEqualByComparingTo("25.00");

            assertThat(later.getRemainingAmount()).isEqualByComparingTo("100.00");
            assertThat(soon.getRemainingAmount()).isEqualByComparingTo("5.00");
            assertThat(order.getStoreCreditAmount()).isEqualByComparingTo("25.00");
            assertThat(movementsSaved()).extracting(StoreCreditTransactionEntity::getType, StoreCreditTransactionEntity::getLotId,
                            StoreCreditTransactionEntity::getAmount)
                    .containsExactly(org.assertj.core.groups.Tuple.tuple(StoreCreditTransactionType.RESTORE, 2L, new BigDecimal("20.00")),
                            org.assertj.core.groups.Tuple.tuple(StoreCreditTransactionType.RESTORE, 1L, new BigDecimal("5.00")));
        }

        @Test
        @DisplayName("all: everything the order still holds, order back to 0")
        void all() {
            assertThat(service.restoreAllForOrder(order)).isEqualByComparingTo("50.00");

            assertThat(soon.getRemainingAmount()).isEqualByComparingTo("30.00");
            assertThat(later.getRemainingAmount()).isEqualByComparingTo("100.00");
            assertThat(order.getStoreCreditAmount()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("an earlier RESTORE counts: only what is still held goes back")
        void earlierRestoreCounts() {
            when(repository.findOrderMovements(5L)).thenReturn(List.of(
                    movement(StoreCreditTransactionType.USE, 1L, "-30.00"), movement(StoreCreditTransactionType.USE, 2L, "-20.00"),
                    movement(StoreCreditTransactionType.RESTORE, 2L, "20.00")));
            order.setStoreCreditAmount(new BigDecimal("30.00"));

            assertThat(service.restoreAllForOrder(order)).isEqualByComparingTo("30.00");
            assertThat(soon.getRemainingAmount()).isEqualByComparingTo("30.00");
            assertThat(later.getRemainingAmount()).isEqualByComparingTo("80.00");
        }
    }

    @Test
    @DisplayName("restoreAllForOrder of an order without store credit: nothing read or written")
    void restoreWithoutCredit() {
        assertThat(service.restoreAllForOrder(OrderEntity.builder().id(9L).build())).isEqualByComparingTo("0");
        verify(repository, never()).findOrderMovements(any());
    }
}
