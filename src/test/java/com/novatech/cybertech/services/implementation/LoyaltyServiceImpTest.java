package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.response.loyalty.LoyaltySummaryResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTierResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTransactionResponseDto;
import com.novatech.cybertech.entities.LoyaltyAccountEntity;
import com.novatech.cybertech.entities.LoyaltyTierEntity;
import com.novatech.cybertech.entities.LoyaltyTransactionEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.entities.enums.LoyaltyTransactionType;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.repositories.LoyaltyAccountRepository;
import com.novatech.cybertech.repositories.LoyaltyTierRepository;
import com.novatech.cybertech.repositories.LoyaltyTransactionRepository;
import com.novatech.cybertech.repositories.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoyaltyServiceImpTest {

    private static final String KEYCLOAK_ID = "kc-loyal";

    @Mock private LoyaltyAccountRepository loyaltyAccountRepository;
    @Mock private LoyaltyTransactionRepository loyaltyTransactionRepository;
    @Mock private LoyaltyTierRepository loyaltyTierRepository;
    @Mock private OrderRepository orderRepository;

    @InjectMocks
    private LoyaltyServiceImp service;

    private UserEntity user;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "pointsValidity", Duration.ofDays(365));
        user = UserEntityBuilder.aValidUserBuilder().id(7L).keycloakId(KEYCLOAK_ID).build();
    }

    private OrderEntity deliveredOrder(final String subtotal, final LocalDateTime deliveredAt) {
        return OrderEntityBuilder.aValidOrderBuilder().id(11L).userEntity(user).status(OrderStatus.DELIVERED)
                .subtotalAmount(new BigDecimal(subtotal)).discountAmount(BigDecimal.ZERO).deliveredAt(deliveredAt).build();
    }

    private static LoyaltyTierEntity tier(final String key, final int points) {
        return LoyaltyTierEntity.builder().tierKey(key).label(key).requiredPoints(points).percentage(new BigDecimal("5.00")).active(true).build();
    }

    @Nested
    class CreditDeliveredOrder {

        @Test
        @DisplayName("first credit: creates the account and an EARN lot expiring after the validity period")
        void createsAccountAndLot() {
            final LocalDateTime deliveredAt = LocalDateTime.of(2026, 11, 16, 10, 0);
            final OrderEntity order = deliveredOrder("249.90", deliveredAt);
            when(loyaltyTransactionRepository.existsByOrder_IdAndType(11L, LoyaltyTransactionType.EARN)).thenReturn(false);
            when(loyaltyAccountRepository.findByUser_Id(7L)).thenReturn(Optional.empty());
            when(loyaltyAccountRepository.save(any(LoyaltyAccountEntity.class))).thenAnswer(inv -> inv.getArgument(0));

            assertThat(service.creditDeliveredOrder(order)).isEqualTo(249);

            final ArgumentCaptor<LoyaltyAccountEntity> account = ArgumentCaptor.forClass(LoyaltyAccountEntity.class);
            verify(loyaltyAccountRepository).save(account.capture());
            assertThat(account.getValue().getUser()).isSameAs(user);
            assertThat(account.getValue().getBalance()).isEqualTo(249);

            final ArgumentCaptor<LoyaltyTransactionEntity> lot = ArgumentCaptor.forClass(LoyaltyTransactionEntity.class);
            verify(loyaltyTransactionRepository).save(lot.capture());
            assertThat(lot.getValue().getType()).isEqualTo(LoyaltyTransactionType.EARN);
            assertThat(lot.getValue().getPoints()).isEqualTo(249);
            assertThat(lot.getValue().getRemainingPoints()).isEqualTo(249);
            assertThat(lot.getValue().getOccurredAt()).isEqualTo(deliveredAt);
            assertThat(lot.getValue().getExpiresAt()).isEqualTo(deliveredAt.plusDays(365));
            assertThat(lot.getValue().getOrder()).isSameAs(order);
        }

        @Test
        void addsToAnExistingBalance() {
            final LoyaltyAccountEntity existing = LoyaltyAccountEntity.builder().user(user).balance(600).build();
            when(loyaltyTransactionRepository.existsByOrder_IdAndType(11L, LoyaltyTransactionType.EARN)).thenReturn(false);
            when(loyaltyAccountRepository.findByUser_Id(7L)).thenReturn(Optional.of(existing));
            when(loyaltyAccountRepository.save(existing)).thenReturn(existing);

            service.creditDeliveredOrder(deliveredOrder("100.00", null));

            assertThat(existing.getBalance()).isEqualTo(700);
        }

        @Test
        @DisplayName("already credited: nothing written (a re-run of the step cannot credit twice)")
        void alreadyCredited() {
            when(loyaltyTransactionRepository.existsByOrder_IdAndType(11L, LoyaltyTransactionType.EARN)).thenReturn(true);

            assertThat(service.creditDeliveredOrder(deliveredOrder("100.00", null))).isZero();
            verifyNoInteractions(loyaltyAccountRepository);
            verify(loyaltyTransactionRepository, never()).save(any());
        }

        @Test
        void zeroPointsWritesNothing() {
            when(loyaltyTransactionRepository.existsByOrder_IdAndType(11L, LoyaltyTransactionType.EARN)).thenReturn(false);

            assertThat(service.creditDeliveredOrder(deliveredOrder("0.99", null))).isZero();
            verifyNoInteractions(loyaltyAccountRepository);
        }

        @Test
        void refusesAnOrderNotDelivered() {
            final OrderEntity shipped = OrderEntityBuilder.aValidOrderBuilder().status(OrderStatus.SHIPPED).build();

            assertThatThrownBy(() -> service.creditDeliveredOrder(shipped)).isInstanceOf(IllegalStateException.class);
            verifyNoInteractions(loyaltyTransactionRepository, loyaltyAccountRepository);
        }
    }

    @Nested
    class ExpireLot {

        private final LocalDateTime now = LocalDateTime.of(2027, 11, 20, 3, 30);

        private LoyaltyTransactionEntity lot(final int remaining, final LocalDateTime expiresAt, final LoyaltyAccountEntity account) {
            return LoyaltyTransactionEntity.builder().id(5L).account(account).type(LoyaltyTransactionType.EARN)
                    .points(300).remainingPoints(remaining).expiresAt(expiresAt).build();
        }

        @Test
        @DisplayName("expired lot: remaining set to 0, balance lowered, EXPIRE movement written")
        void expires() {
            final LoyaltyAccountEntity account = LoyaltyAccountEntity.builder().user(user).balance(500).build();
            final LoyaltyTransactionEntity lot = lot(120, now.minusDays(1), account);
            when(loyaltyTransactionRepository.findById(5L)).thenReturn(Optional.of(lot));

            assertThat(service.expireLot(5L, now)).isEqualTo(120);

            assertThat(lot.getRemainingPoints()).isZero();
            assertThat(account.getBalance()).isEqualTo(380);
            final ArgumentCaptor<LoyaltyTransactionEntity> saved = ArgumentCaptor.forClass(LoyaltyTransactionEntity.class);
            verify(loyaltyTransactionRepository, times(2)).save(saved.capture());
            final LoyaltyTransactionEntity expiry = saved.getAllValues().get(1);
            assertThat(expiry.getType()).isEqualTo(LoyaltyTransactionType.EXPIRE);
            assertThat(expiry.getPoints()).isEqualTo(-120);
            assertThat(expiry.getOccurredAt()).isEqualTo(now);
            assertThat(expiry.getOrder()).isNull();
        }

        @Test
        void notExpiredYet() {
            when(loyaltyTransactionRepository.findById(5L)).thenReturn(Optional.of(lot(120, now.plusMinutes(1), null)));
            assertThat(service.expireLot(5L, now)).isZero();
            verify(loyaltyTransactionRepository, never()).save(any());
        }

        @Test
        void alreadyEmpty() {
            when(loyaltyTransactionRepository.findById(5L)).thenReturn(Optional.of(lot(0, now.minusDays(1), null)));
            assertThat(service.expireLot(5L, now)).isZero();
        }

        @Test
        void notALot() {
            final LoyaltyTransactionEntity redeem = LoyaltyTransactionEntity.builder().type(LoyaltyTransactionType.REDEEM).points(-500).build();
            when(loyaltyTransactionRepository.findById(5L)).thenReturn(Optional.of(redeem));
            assertThat(service.expireLot(5L, now)).isZero();
        }

        @Test
        void missing() {
            when(loyaltyTransactionRepository.findById(5L)).thenReturn(Optional.empty());
            assertThat(service.expireLot(5L, now)).isZero();
            verifyNoInteractions(loyaltyAccountRepository);
        }
    }

    @Nested
    class Summary {

        @Test
        @DisplayName("never earned: zeros, pending orders still listed, nothing unlocked")
        void noAccount() {
            final OrderEntity paid = OrderEntityBuilder.aValidOrderBuilder().status(OrderStatus.PAID)
                    .subtotalAmount(new BigDecimal("80.40")).discountAmount(BigDecimal.ZERO).build();
            when(loyaltyAccountRepository.findByUser_KeycloakId(KEYCLOAK_ID)).thenReturn(Optional.empty());
            when(orderRepository.findByKeycloakIdAndStatusIn(eq(KEYCLOAK_ID), anyCollection())).thenReturn(List.of(paid));
            when(loyaltyTierRepository.findByActiveTrueOrderByRequiredPointsAsc()).thenReturn(List.of(tier("BRONZE", 500)));

            final LoyaltySummaryResponseDto summary = service.getMySummary(KEYCLOAK_ID);

            assertThat(summary.availablePoints()).isZero();
            assertThat(summary.pendingPoints()).isEqualTo(80);
            assertThat(summary.pendingOrders()).singleElement().satisfies(p -> {
                assertThat(p.orderUuid()).isEqualTo(paid.getUuid());
                assertThat(p.orderStatus()).isEqualTo(OrderStatus.PAID);
            });
            assertThat(summary.nextExpiringPoints()).isZero();
            assertThat(summary.nextExpirationAt()).isNull();
            assertThat(summary.unlockedTierKeys()).isEmpty();
            assertThat(summary.tiers()).extracting(LoyaltyTierResponseDto::tierKey).containsExactly("BRONZE");
            verifyNoInteractions(loyaltyTransactionRepository);
        }

        @Test
        @DisplayName("with points: balance, next lot to expire, tiers unlocked up to the balance; orders worth 0 points hidden")
        void withAccount() {
            final LoyaltyAccountEntity account = LoyaltyAccountEntity.builder().user(user).balance(1_200).build();
            final LocalDateTime expiry = LocalDateTime.of(2027, 3, 1, 12, 0);
            final OrderEntity tiny = OrderEntityBuilder.aValidOrderBuilder().status(OrderStatus.SHIPPED)
                    .subtotalAmount(new BigDecimal("0.50")).discountAmount(BigDecimal.ZERO).build();
            when(loyaltyAccountRepository.findByUser_KeycloakId(KEYCLOAK_ID)).thenReturn(Optional.of(account));
            when(orderRepository.findByKeycloakIdAndStatusIn(eq(KEYCLOAK_ID), anyCollection())).thenReturn(List.of(tiny));
            when(loyaltyTransactionRepository.findFirstByAccountAndTypeAndRemainingPointsGreaterThanOrderByExpiresAtAsc(account, LoyaltyTransactionType.EARN, 0))
                    .thenReturn(Optional.of(LoyaltyTransactionEntity.builder().remainingPoints(300).expiresAt(expiry).build()));
            when(loyaltyTierRepository.findByActiveTrueOrderByRequiredPointsAsc())
                    .thenReturn(List.of(tier("BRONZE", 500), tier("SILVER", 1_000), tier("GOLD", 2_500)));

            final LoyaltySummaryResponseDto summary = service.getMySummary(KEYCLOAK_ID);

            assertThat(summary.availablePoints()).isEqualTo(1_200);
            assertThat(summary.pendingPoints()).isZero();
            assertThat(summary.pendingOrders()).isEmpty();
            assertThat(summary.nextExpiringPoints()).isEqualTo(300);
            assertThat(summary.nextExpirationAt()).isEqualTo(expiry);
            assertThat(summary.unlockedTierKeys()).containsExactly("BRONZE", "SILVER");
        }
    }

    @Test
    void historyMapsEveryField() {
        final UUID orderUuid = UUID.randomUUID();
        final LoyaltyTransactionEntity earn = LoyaltyTransactionEntity.builder().uuid(UUID.randomUUID()).type(LoyaltyTransactionType.EARN)
                .points(249).remainingPoints(249).occurredAt(LocalDateTime.now()).expiresAt(LocalDateTime.now().plusYears(1))
                .order(OrderEntityBuilder.aValidOrderBuilder().uuid(orderUuid).build()).build();
        final LoyaltyTransactionEntity expire = LoyaltyTransactionEntity.builder().type(LoyaltyTransactionType.EXPIRE).points(-10).build();
        final PageRequest page = PageRequest.of(0, 20);
        when(loyaltyTransactionRepository.findByAccount_User_KeycloakId(KEYCLOAK_ID, page)).thenReturn(new PageImpl<>(List.of(earn, expire), page, 2));

        final List<LoyaltyTransactionResponseDto> content = service.getMyHistory(KEYCLOAK_ID, page).getContent();

        assertThat(content.get(0).uuid()).isEqualTo(earn.getUuid());
        assertThat(content.get(0).points()).isEqualTo(249);
        assertThat(content.get(0).remainingPoints()).isEqualTo(249);
        assertThat(content.get(0).orderUuid()).isEqualTo(orderUuid);
        assertThat(content.get(1).type()).isEqualTo(LoyaltyTransactionType.EXPIRE);
        assertThat(content.get(1).orderUuid()).isNull();
    }

    @Test
    void tiersMapEveryField() {
        final LoyaltyTierEntity gold = LoyaltyTierEntity.builder().tierKey("GOLD").label("Or").requiredPoints(2_500)
                .fixedAmount(new BigDecimal("25.00")).minOrderAmount(new BigDecimal("100.00")).maxDiscountAmount(new BigDecimal("30.00"))
                .freeShipping(true).active(true).build();
        when(loyaltyTierRepository.findByActiveTrueOrderByRequiredPointsAsc()).thenReturn(List.of(gold));

        assertThat(service.getTiers()).singleElement().isEqualTo(LoyaltyTierResponseDto.builder().tierKey("GOLD").label("Or")
                .requiredPoints(2_500).fixedAmount(new BigDecimal("25.00")).minOrderAmount(new BigDecimal("100.00"))
                .maxDiscountAmount(new BigDecimal("30.00")).freeShipping(true).build());
    }
}
