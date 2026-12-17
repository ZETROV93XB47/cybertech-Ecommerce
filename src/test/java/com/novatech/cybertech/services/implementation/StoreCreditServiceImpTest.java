package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.response.storecredit.StoreCreditSummaryResponseDto;
import com.novatech.cybertech.dto.response.storecredit.StoreCreditTransactionResponseDto;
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
            when(repository.findById(8L)).thenReturn(Optional.of(lot));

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
            when(repository.findById(1L)).thenReturn(Optional.of(lot("10.00", now.plusDays(1))));
            when(repository.findById(2L)).thenReturn(Optional.of(lot("0.00", now.minusDays(1))));
            when(repository.findById(3L)).thenReturn(Optional.empty());

            assertThat(service.expireLot(1L, now)).isEqualByComparingTo("0");
            assertThat(service.expireLot(2L, now)).isEqualByComparingTo("0");
            assertThat(service.expireLot(3L, now)).isEqualByComparingTo("0");
            verify(repository, never()).save(any());
        }
    }
}
