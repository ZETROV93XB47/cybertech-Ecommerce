package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.entities.enums.ReturnReason;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.LoyaltyRedemptionLotEntity;
import com.novatech.cybertech.repositories.LoyaltyRedemptionLotRepository;
import static org.assertj.core.api.Assertions.tuple;
import com.novatech.cybertech.dto.data.DiscountContext;
import com.novatech.cybertech.dto.data.LoyaltyReward;
import com.novatech.cybertech.dto.response.order.PriceCalculationResultDto;
import com.novatech.cybertech.entities.enums.DiscountCalculationType;
import com.novatech.cybertech.exceptions.InsufficientLoyaltyPointsException;
import com.novatech.cybertech.exceptions.LoyaltyRewardMinimumNotReachedException;
import com.novatech.cybertech.exceptions.LoyaltyRewardNotCombinableException;
import com.novatech.cybertech.exceptions.LoyaltyTierNotFoundException;
import static com.novatech.cybertech.constants.CyberTechAppConstants.NO_DISCOUNT_KEY;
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
    @Mock private LoyaltyRedemptionLotRepository loyaltyRedemptionLotRepository;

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
            when(loyaltyTransactionRepository.findFirstByAccountAndRemainingPointsGreaterThanOrderByExpiresAtAsc(account, 0))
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

    @Test
    @DisplayName("expireLot: points given back on a canceled reward (REDEEM_CANCELED lot) expire too")
    void expiresAGivenBackLot() {
        final LocalDateTime now = LocalDateTime.of(2027, 6, 1, 3, 30);
        final LoyaltyAccountEntity account = LoyaltyAccountEntity.builder().user(user).balance(500).build();
        final LoyaltyTransactionEntity lot = LoyaltyTransactionEntity.builder().account(account).type(LoyaltyTransactionType.REDEEM_CANCELED)
                .points(500).remainingPoints(500).expiresAt(now.minusDays(1)).build();
        when(loyaltyTransactionRepository.findById(9L)).thenReturn(Optional.of(lot));

        assertThat(service.expireLot(9L, now)).isEqualTo(500);
        assertThat(account.getBalance()).isZero();
    }

    private static LoyaltyTierEntity rewardTier(final String key, final int points) {
        return LoyaltyTierEntity.builder().tierKey(key).label(key).requiredPoints(points).active(true).build();
    }

    private LoyaltyTransactionEntity lot(final LoyaltyAccountEntity account, final int remaining, final LocalDateTime expiresAt) {
        return LoyaltyTransactionEntity.builder().account(account).type(LoyaltyTransactionType.EARN)
                .points(remaining).remainingPoints(remaining).expiresAt(expiresAt).build();
    }

    private OrderEntity rewardOrder(final String tierKey, final Integer cost) {
        return OrderEntityBuilder.aValidOrderBuilder().id(21L).userEntity(user).status(OrderStatus.AWAITING_PAYMENT)
                .loyaltyTierKey(tierKey).loyaltyPointsSpent(cost).build();
    }

    @Nested
    class ResolveReward {

        @Test
        @DisplayName("no tier key: no reward, nothing read")
        void noTierKey() {
            assertThat(service.resolveReward(user, null, NO_DISCOUNT_KEY)).isNull();
            assertThat(service.resolveReward(user, "  ", NO_DISCOUNT_KEY)).isNull();
            verifyNoInteractions(loyaltyTierRepository, loyaltyAccountRepository);
        }

        @Test
        @DisplayName("with a discount campaign: refused (400), rewards and campaigns are never combined")
        void withACampaign() {
            assertThatThrownBy(() -> service.resolveReward(user, "GOLD", "BLACK_FRIDAY"))
                    .isInstanceOf(LoyaltyRewardNotCombinableException.class)
                    .hasMessageContaining("BLACK_FRIDAY");
            verifyNoInteractions(loyaltyTierRepository);
        }

        @Test
        @DisplayName("unknown or inactive tier: 404")
        void unknownOrInactive() {
            when(loyaltyTierRepository.findByTierKey("NOPE")).thenReturn(Optional.empty());
            final LoyaltyTierEntity off = rewardTier("OFF", 500);
            off.setActive(false);
            when(loyaltyTierRepository.findByTierKey("OFF")).thenReturn(Optional.of(off));

            assertThatThrownBy(() -> service.resolveReward(user, "NOPE", NO_DISCOUNT_KEY)).isInstanceOf(LoyaltyTierNotFoundException.class);
            assertThatThrownBy(() -> service.resolveReward(user, "OFF", NO_DISCOUNT_KEY)).isInstanceOf(LoyaltyTierNotFoundException.class);
        }

        @Test
        @DisplayName("not enough points (or no account): 409 with the cost and the available points")
        void notEnoughPoints() {
            when(loyaltyTierRepository.findByTierKey("GOLD")).thenReturn(Optional.of(rewardTier("GOLD", 2_500)));
            when(loyaltyAccountRepository.findByUser_Id(7L))
                    .thenReturn(Optional.of(LoyaltyAccountEntity.builder().balance(2_499).build()))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.resolveReward(user, "GOLD", NO_DISCOUNT_KEY))
                    .isInstanceOf(InsufficientLoyaltyPointsException.class)
                    .hasMessage("Reward GOLD costs 2500 point(s), 2499 available");
            assertThatThrownBy(() -> service.resolveReward(user, "GOLD", NO_DISCOUNT_KEY))
                    .isInstanceOf(InsufficientLoyaltyPointsException.class)
                    .hasMessageContaining("0 available");
        }

        @Test
        @DisplayName("percentage tier with free shipping: PERCENTAGE terms keyed LOYALTY_<tier>, free shipping")
        void percentageWithFreeShipping() {
            final LoyaltyTierEntity platinum = rewardTier("PLATINUM", 5_000);
            platinum.setPercentage(new BigDecimal("8.00"));
            platinum.setFreeShipping(true);
            when(loyaltyTierRepository.findByTierKey("PLATINUM")).thenReturn(Optional.of(platinum));
            when(loyaltyAccountRepository.findByUser_Id(7L)).thenReturn(Optional.of(LoyaltyAccountEntity.builder().balance(5_000).build()));

            final LoyaltyReward reward = service.resolveReward(user, "PLATINUM", NO_DISCOUNT_KEY);

            assertThat(reward.tierKey()).isEqualTo("PLATINUM");
            assertThat(reward.requiredPoints()).isEqualTo(5_000);
            final DiscountContext terms = reward.terms();
            assertThat(terms.discountKey()).isEqualTo("LOYALTY_PLATINUM");
            assertThat(terms.calculationType()).isEqualTo(DiscountCalculationType.PERCENTAGE);
            assertThat(terms.percentage()).isEqualByComparingTo("8.00");
            assertThat(terms.grantsFreeShipping()).isTrue();
            assertThat(terms.maxUsesPerUser()).isNull();
        }

        @Test
        @DisplayName("voucher tier: FIXED_AMOUNT terms with its minimum, no free shipping")
        void voucher() {
            final LoyaltyTierEntity gold = rewardTier("GOLD", 2_500);
            gold.setFixedAmount(new BigDecimal("25.00"));
            gold.setMinOrderAmount(new BigDecimal("100.00"));
            when(loyaltyTierRepository.findByTierKey("GOLD")).thenReturn(Optional.of(gold));
            when(loyaltyAccountRepository.findByUser_Id(7L)).thenReturn(Optional.of(LoyaltyAccountEntity.builder().balance(3_000).build()));

            final DiscountContext terms = service.resolveReward(user, "GOLD", NO_DISCOUNT_KEY).terms();

            assertThat(terms.calculationType()).isEqualTo(DiscountCalculationType.FIXED_AMOUNT);
            assertThat(terms.fixedAmount()).isEqualByComparingTo("25.00");
            assertThat(terms.minOrderAmount()).isEqualByComparingTo("100.00");
            assertThat(terms.grantsFreeShipping()).isFalse();
        }

        @Test
        @DisplayName("tier with neither percentage nor amount: NONE terms (free shipping only)")
        void freeShippingOnly() {
            final LoyaltyTierEntity ship = rewardTier("SHIP", 500);
            ship.setFreeShipping(true);
            when(loyaltyTierRepository.findByTierKey("SHIP")).thenReturn(Optional.of(ship));
            when(loyaltyAccountRepository.findByUser_Id(7L)).thenReturn(Optional.of(LoyaltyAccountEntity.builder().balance(500).build()));

            final DiscountContext terms = service.resolveReward(user, "SHIP", NO_DISCOUNT_KEY).terms();

            assertThat(terms.calculationType()).isEqualTo(DiscountCalculationType.NONE);
            assertThat(terms.grantsFreeShipping()).isTrue();
        }
    }

    @Nested
    class CheckRewardApplicable {

        private LoyaltyReward goldReward() {
            return new LoyaltyReward("GOLD", 2_500, DiscountContext.builder().discountKey("LOYALTY_GOLD")
                    .calculationType(DiscountCalculationType.FIXED_AMOUNT).fixedAmount(new BigDecimal("25.00"))
                    .minOrderAmount(new BigDecimal("100.00")).build());
        }

        @Test
        void noRewardOrNoMinimum() {
            final PriceCalculationResultDto price = PriceCalculationResultDto.builder().baseAmount(new BigDecimal("10.00")).build();
            service.checkRewardApplicable(null, price);
            service.checkRewardApplicable(new LoyaltyReward("BRONZE", 500, DiscountContext.builder().build()), price);
        }

        @Test
        @DisplayName("subtotal below the reward's minimum: 409, the points are not spent for nothing")
        void belowMinimum() {
            final PriceCalculationResultDto price = PriceCalculationResultDto.builder().baseAmount(new BigDecimal("99.99")).build();
            assertThatThrownBy(() -> service.checkRewardApplicable(goldReward(), price))
                    .isInstanceOf(LoyaltyRewardMinimumNotReachedException.class)
                    .hasMessage("Reward GOLD needs a products subtotal of at least 100.00, the cart is 99.99");
        }

        @Test
        void atTheMinimum() {
            service.checkRewardApplicable(goldReward(), PriceCalculationResultDto.builder().baseAmount(new BigDecimal("100.00")).build());
        }
    }

    @Nested
    class Redeem {

        @Test
        @DisplayName("order without reward: nothing spent")
        void noReward() {
            assertThat(service.redeem(rewardOrder(null, null))).isZero();
            assertThat(service.redeem(rewardOrder("GOLD", 0))).isZero();
            verifyNoInteractions(loyaltyAccountRepository, loyaltyTransactionRepository);
        }

        @Test
        @DisplayName("spends the lots that expire first, lowers the balance and records a REDEEM movement")
        void spendsOldestLotsFirst() {
            final LoyaltyAccountEntity account = LoyaltyAccountEntity.builder().user(user).balance(1_200).build();
            final LocalDateTime base = LocalDateTime.of(2027, 1, 1, 0, 0);
            final LoyaltyTransactionEntity first = lot(account, 300, base);
            final LoyaltyTransactionEntity second = lot(account, 400, base.plusMonths(1));
            final LoyaltyTransactionEntity third = lot(account, 500, base.plusMonths(2));
            when(loyaltyAccountRepository.findByUser_Id(7L)).thenReturn(Optional.of(account));
            when(loyaltyTransactionRepository.findByAccountAndRemainingPointsGreaterThanOrderByExpiresAtAscIdAsc(account, 0))
                    .thenReturn(List.of(first, second, third));
            final OrderEntity order = rewardOrder("BRONZE", 500);

            assertThat(service.redeem(order)).isEqualTo(500);

            assertThat(first.getRemainingPoints()).isZero();
            assertThat(second.getRemainingPoints()).isEqualTo(200);
            assertThat(third.getRemainingPoints()).isEqualTo(500);
            assertThat(account.getBalance()).isEqualTo(700);
            verify(loyaltyTransactionRepository).saveAll(List.of(first, second));
            final ArgumentCaptor<LoyaltyTransactionEntity> movement = ArgumentCaptor.forClass(LoyaltyTransactionEntity.class);
            verify(loyaltyTransactionRepository).save(movement.capture());
            assertThat(movement.getValue().getType()).isEqualTo(LoyaltyTransactionType.REDEEM);
            assertThat(movement.getValue().getPoints()).isEqualTo(-500);
            assertThat(movement.getValue().getRemainingPoints()).isNull();
            assertThat(movement.getValue().getOrder()).isSameAs(order);
            assertThat(movement.getValue().getTierKey()).isEqualTo("BRONZE");

            // Where the points came from, so a cancellation gives them back to the same lots.
            @SuppressWarnings("unchecked")
            final ArgumentCaptor<List<LoyaltyRedemptionLotEntity>> allocations = ArgumentCaptor.forClass(List.class);
            verify(loyaltyRedemptionLotRepository).saveAll(allocations.capture());
            assertThat(allocations.getValue()).extracting(LoyaltyRedemptionLotEntity::getLot, LoyaltyRedemptionLotEntity::getPoints)
                    .containsExactly(tuple(first, 300), tuple(second, 200));
            assertThat(allocations.getValue()).allSatisfy(a -> assertThat(a.getRedemption()).isSameAs(movement.getValue()));
        }

        @Test
        @DisplayName("balance spent in the meantime (or no account): 409, nothing written")
        void balanceNoLongerEnough() {
            when(loyaltyAccountRepository.findByUser_Id(7L))
                    .thenReturn(Optional.of(LoyaltyAccountEntity.builder().balance(400).build()))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.redeem(rewardOrder("BRONZE", 500)))
                    .isInstanceOf(InsufficientLoyaltyPointsException.class).hasMessageContaining("400 available");
            assertThatThrownBy(() -> service.redeem(rewardOrder("BRONZE", 500)))
                    .isInstanceOf(InsufficientLoyaltyPointsException.class).hasMessageContaining("0 available");
            verify(loyaltyTransactionRepository, never()).save(any());
        }

        @Test
        @DisplayName("lots holding fewer points than the balance: refused, nothing written")
        void lotsAndBalanceDisagree() {
            final LoyaltyAccountEntity account = LoyaltyAccountEntity.builder().user(user).balance(600).build();
            when(loyaltyAccountRepository.findByUser_Id(7L)).thenReturn(Optional.of(account));
            when(loyaltyTransactionRepository.findByAccountAndRemainingPointsGreaterThanOrderByExpiresAtAscIdAsc(account, 0))
                    .thenReturn(List.of(lot(account, 100, LocalDateTime.of(2027, 1, 1, 0, 0))));

            assertThatThrownBy(() -> service.redeem(rewardOrder("BRONZE", 500))).isInstanceOf(IllegalStateException.class);
            verify(loyaltyTransactionRepository, never()).saveAll(any());
            assertThat(account.getBalance()).isEqualTo(600);
        }
    }

    @Nested
    class RestoreRedeemedPoints {

        @Test
        @DisplayName("gives the points back once, to the lots they came from (original expiry kept); an expired lot gets nothing back")
        void givesBackToTheOriginalLots() {
            final LoyaltyAccountEntity account = LoyaltyAccountEntity.builder().user(user).balance(100).build();
            final OrderEntity order = rewardOrder("GOLD", 2_500);
            order.setStatus(OrderStatus.CANCELED);
            final LoyaltyTransactionEntity redeem = LoyaltyTransactionEntity.builder().account(account).type(LoyaltyTransactionType.REDEEM)
                    .points(-2_500).tierKey("GOLD").build();
            final LocalDateTime soon = LocalDateTime.now().plusDays(10);
            final LoyaltyTransactionEntity valid = lot(account, 0, soon);
            final LoyaltyTransactionEntity alsoValid = lot(account, 100, soon.plusMonths(3));
            final LoyaltyTransactionEntity expired = lot(account, 0, LocalDateTime.now().minusDays(1));
            when(loyaltyTransactionRepository.findByOrder_IdAndType(21L, LoyaltyTransactionType.REDEEM)).thenReturn(Optional.of(redeem));
            when(loyaltyTransactionRepository.existsByOrder_IdAndType(21L, LoyaltyTransactionType.REDEEM_CANCELED)).thenReturn(false);
            when(loyaltyRedemptionLotRepository.findByRedemption(redeem)).thenReturn(List.of(
                    LoyaltyRedemptionLotEntity.builder().redemption(redeem).lot(expired).points(400).build(),
                    LoyaltyRedemptionLotEntity.builder().redemption(redeem).lot(valid).points(1_000).build(),
                    LoyaltyRedemptionLotEntity.builder().redemption(redeem).lot(alsoValid).points(1_100).build()));

            assertThat(service.restoreRedeemedPoints(order)).isEqualTo(2_100);

            assertThat(valid.getRemainingPoints()).isEqualTo(1_000);
            assertThat(valid.getExpiresAt()).isEqualTo(soon);
            assertThat(alsoValid.getRemainingPoints()).isEqualTo(1_200);
            assertThat(expired.getRemainingPoints()).isZero();
            assertThat(account.getBalance()).isEqualTo(2_200);
            verify(loyaltyTransactionRepository).saveAll(List.of(valid, alsoValid));
            final ArgumentCaptor<LoyaltyTransactionEntity> movement = ArgumentCaptor.forClass(LoyaltyTransactionEntity.class);
            verify(loyaltyTransactionRepository).save(movement.capture());
            assertThat(movement.getValue().getType()).isEqualTo(LoyaltyTransactionType.REDEEM_CANCELED);
            assertThat(movement.getValue().getPoints()).isEqualTo(2_100);
            assertThat(movement.getValue().getRemainingPoints()).isNull();
            assertThat(movement.getValue().getExpiresAt()).isNull();
            assertThat(movement.getValue().getTierKey()).isEqualTo("GOLD");
            assertThat(movement.getValue().getOrder()).isSameAs(order);
        }

        @Test
        @DisplayName("every lot expired in the meantime: 0 point back, but the order is still marked done")
        void allLotsExpired() {
            final LoyaltyAccountEntity account = LoyaltyAccountEntity.builder().user(user).balance(0).build();
            final OrderEntity order = rewardOrder("BRONZE", 500);
            final LoyaltyTransactionEntity redeem = LoyaltyTransactionEntity.builder().account(account).type(LoyaltyTransactionType.REDEEM)
                    .points(-500).tierKey("BRONZE").build();
            when(loyaltyTransactionRepository.findByOrder_IdAndType(21L, LoyaltyTransactionType.REDEEM)).thenReturn(Optional.of(redeem));
            when(loyaltyTransactionRepository.existsByOrder_IdAndType(21L, LoyaltyTransactionType.REDEEM_CANCELED)).thenReturn(false);
            when(loyaltyRedemptionLotRepository.findByRedemption(redeem)).thenReturn(List.of(LoyaltyRedemptionLotEntity.builder()
                    .redemption(redeem).lot(lot(account, 0, LocalDateTime.now().minusMinutes(1))).points(500).build()));

            assertThat(service.restoreRedeemedPoints(order)).isZero();

            assertThat(account.getBalance()).isZero();
            final ArgumentCaptor<LoyaltyTransactionEntity> movement = ArgumentCaptor.forClass(LoyaltyTransactionEntity.class);
            verify(loyaltyTransactionRepository).save(movement.capture());
            assertThat(movement.getValue().getType()).isEqualTo(LoyaltyTransactionType.REDEEM_CANCELED);
            assertThat(movement.getValue().getPoints()).isZero();
        }

        @Test
        @DisplayName("already given back, nothing spent, or unsaved order: no-op")
        void noOp() {
            final OrderEntity order = rewardOrder("GOLD", 2_500);
            when(loyaltyTransactionRepository.findByOrder_IdAndType(21L, LoyaltyTransactionType.REDEEM))
                    .thenReturn(Optional.of(LoyaltyTransactionEntity.builder().points(-2_500).build()))
                    .thenReturn(Optional.empty());
            when(loyaltyTransactionRepository.existsByOrder_IdAndType(21L, LoyaltyTransactionType.REDEEM_CANCELED)).thenReturn(true);

            assertThat(service.restoreRedeemedPoints(order)).isZero();
            assertThat(service.restoreRedeemedPoints(order)).isZero();
            ReflectionTestUtils.setField(order, "id", null);
            assertThat(service.restoreRedeemedPoints(order)).isZero();
            verify(loyaltyTransactionRepository, never()).save(any());
            verifyNoInteractions(loyaltyAccountRepository);
        }

        @Test
        @DisplayName("releaseOrder: gives the points back, then unlinks the order's movements")
        void releaseOrder() {
            final OrderEntity order = rewardOrder(null, null);
            when(loyaltyTransactionRepository.findByOrder_IdAndType(21L, LoyaltyTransactionType.REDEEM)).thenReturn(Optional.empty());

            service.releaseOrder(order);

            verify(loyaltyTransactionRepository).detachOrder(21L);
            ReflectionTestUtils.setField(order, "id", null);
            service.releaseOrder(order);
            verify(loyaltyTransactionRepository, times(1)).detachOrder(any());
        }
    }

    @Nested
    class RemoveReturnedPoints {

        private LoyaltyAccountEntity account;
        private OrderEntity order;

        @BeforeEach
        void setUp() {
            account = LoyaltyAccountEntity.builder().user(user).balance(500).build();
            order = deliveredOrder("1000.00", LocalDateTime.now().minusDays(2));
        }

        @Test
        @DisplayName("takes floor(products refunded) points from the lots expiring first and records a RETURN transaction on the return")
        void takesThePointsFromTheLotsExpiringFirst() {
            final ReturnRequestEntity returnRequest = aReturn(1L, "120.99", "0.00", false);
            earned(1_000);
            final LoyaltyTransactionEntity first = lot(account, 100, LocalDateTime.now().plusDays(10));
            final LoyaltyTransactionEntity second = lot(account, 400, LocalDateTime.now().plusDays(200));
            when(loyaltyTransactionRepository.findByAccountAndRemainingPointsGreaterThanOrderByExpiresAtAscIdAsc(account, 0))
                    .thenReturn(List.of(first, second));

            assertThat(service.removeReturnedPoints(returnRequest, BigDecimal.ZERO)).isEqualTo(120);

            assertThat(first.getRemainingPoints()).isZero();
            assertThat(second.getRemainingPoints()).isEqualTo(380);
            assertThat(account.getBalance()).isEqualTo(380);
            final LoyaltyTransactionEntity tx = savedReturnTransaction();
            assertThat(tx.getType()).isEqualTo(LoyaltyTransactionType.RETURN);
            assertThat(tx.getPoints()).isEqualTo(-120);
            assertThat(tx.getReturnRequest()).isSameAs(returnRequest);
            assertThat(tx.getOrder()).isNull();
            assertThat(tx.getDescription()).isEqualTo("Retour " + returnRequest.getUuid() + " : 120 point(s) à retirer, 120 retiré(s)");
        }

        @Test
        @DisplayName("never below 0: the shortfall is written in the description")
        void clampsAtZeroAndRecordsTheShortfall() {
            account.setBalance(30);
            final ReturnRequestEntity returnRequest = aReturn(1L, "110.00", "10.00", false);
            earned(1_000);
            final LoyaltyTransactionEntity onlyLot = lot(account, 30, LocalDateTime.now().plusDays(10));
            when(loyaltyTransactionRepository.findByAccountAndRemainingPointsGreaterThanOrderByExpiresAtAscIdAsc(account, 0))
                    .thenReturn(List.of(onlyLot));

            assertThat(service.removeReturnedPoints(returnRequest, BigDecimal.ZERO)).isEqualTo(30);

            assertThat(account.getBalance()).isZero();
            assertThat(onlyLot.getRemainingPoints()).isZero();
            final LoyaltyTransactionEntity tx = savedReturnTransaction();
            assertThat(tx.getPoints()).isEqualTo(-30);
            assertThat(tx.getDescription()).isEqualTo("Retour " + returnRequest.getUuid()
                    + " : 100 point(s) à retirer, 30 retiré(s), 70 non retiré(s) (solde insuffisant)");
        }

        @Test
        @DisplayName("total return: whatever is left of the points earned on the order")
        void totalReturnTakesTheRestOfTheEarnedPoints() {
            final ReturnRequestEntity returnRequest = aReturn(2L, "610.00", "10.00", true);
            earned(1_000);
            when(loyaltyTransactionRepository.findByAccountAndRemainingPointsGreaterThanOrderByExpiresAtAscIdAsc(account, 0))
                    .thenReturn(List.of(lot(account, 500, LocalDateTime.now().plusDays(10))));

            // 400 already taken back by an earlier return of the order.
            assertThat(service.removeReturnedPoints(returnRequest, new BigDecimal("400.00"))).isEqualTo(500);
            assertThat(savedReturnTransaction().getDescription()).contains("600 point(s) à retirer, 500 retiré(s), 100 non retiré(s)");
        }

        @Test
        @DisplayName("an order whose points were never credited takes nothing back")
        void pointsNeverCredited_nothing() {
            when(loyaltyTransactionRepository.findByOrder_IdAndType(11L, LoyaltyTransactionType.EARN)).thenReturn(Optional.empty());

            assertThat(service.removeReturnedPoints(aReturn(1L, "100.00", "0.00", false), BigDecimal.ZERO)).isZero();

            verify(loyaltyTransactionRepository, never()).save(any());
            verifyNoInteractions(loyaltyAccountRepository);
        }

        @Test
        @DisplayName("idempotent: a return whose points were already taken back takes nothing more")
        void alreadyTakenBack_nothing() {
            earned(1_000);
            when(loyaltyTransactionRepository.existsByReturnRequest_Id(1L)).thenReturn(true);

            assertThat(service.removeReturnedPoints(aReturn(1L, "100.00", "0.00", false), BigDecimal.ZERO)).isZero();

            verify(loyaltyTransactionRepository, never()).save(any());
            verifyNoInteractions(loyaltyAccountRepository);
        }

        private void earned(final int points) {
            when(loyaltyTransactionRepository.findByOrder_IdAndType(11L, LoyaltyTransactionType.EARN))
                    .thenReturn(Optional.of(LoyaltyTransactionEntity.builder().account(account).order(order)
                            .type(LoyaltyTransactionType.EARN).points(points).build()));
        }

        private ReturnRequestEntity aReturn(final Long id, final String refund, final String shipping, final boolean total) {
            return ReturnRequestEntity.builder().id(id).uuid(UUID.randomUUID()).order(order).user(user)
                    .status(ReturnStatus.ACCEPTED).reason(ReturnReason.WITHDRAWAL)
                    .refundAmount(new BigDecimal(refund)).refundShippingAmount(new BigDecimal(shipping)).totalReturn(total).build();
        }

        private LoyaltyTransactionEntity savedReturnTransaction() {
            final ArgumentCaptor<LoyaltyTransactionEntity> tx = ArgumentCaptor.forClass(LoyaltyTransactionEntity.class);
            verify(loyaltyTransactionRepository).save(tx.capture());
            return tx.getValue();
        }
    }
}
