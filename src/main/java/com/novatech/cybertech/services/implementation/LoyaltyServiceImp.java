package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.response.loyalty.LoyaltySummaryResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTierResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTransactionResponseDto;
import com.novatech.cybertech.dto.response.loyalty.PendingLoyaltyPointsDto;
import com.novatech.cybertech.entities.LoyaltyAccountEntity;
import com.novatech.cybertech.entities.LoyaltyTierEntity;
import com.novatech.cybertech.entities.LoyaltyTransactionEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.enums.LoyaltyTransactionType;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.repositories.LoyaltyAccountRepository;
import com.novatech.cybertech.repositories.LoyaltyTierRepository;
import com.novatech.cybertech.repositories.LoyaltyTransactionRepository;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.services.core.LoyaltyService;
import com.novatech.cybertech.utils.LoyaltyPointsUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class LoyaltyServiceImp implements LoyaltyService {

    /** Paid, not delivered yet: their points are pending. A cancellation drops them by itself. */
    private static final Set<OrderStatus> PENDING_POINTS_STATUSES =
            EnumSet.of(OrderStatus.PAID, OrderStatus.AWAITING_SHIPPING, OrderStatus.SHIPPED);

    private final LoyaltyAccountRepository loyaltyAccountRepository;
    private final LoyaltyTransactionRepository loyaltyTransactionRepository;
    private final LoyaltyTierRepository loyaltyTierRepository;
    private final OrderRepository orderRepository;

    @Value("${cybertech.loyalty.points-validity:365d}")
    private Duration pointsValidity;

    @Override
    @Transactional
    public int creditDeliveredOrder(final OrderEntity order) {
        if (order.getStatus() != OrderStatus.DELIVERED) {
            throw new IllegalStateException("Order " + order.getUuid() + " is " + order.getStatus() + ", not DELIVERED");
        }
        if (loyaltyTransactionRepository.existsByOrder_IdAndType(order.getId(), LoyaltyTransactionType.EARN)) {
            log.info("Loyalty points of order {} already credited", order.getUuid());
            return 0;
        }
        final int points = LoyaltyPointsUtils.pointsFor(order);
        if (points <= 0) {
            return 0;
        }
        final LoyaltyAccountEntity account = loyaltyAccountRepository.findByUser_Id(order.getUserEntity().getId())
                .orElseGet(() -> LoyaltyAccountEntity.builder().user(order.getUserEntity()).balance(0).build());
        account.setBalance(account.getBalance() + points);
        final LoyaltyAccountEntity saved = loyaltyAccountRepository.save(account);

        final LocalDateTime earnedAt = order.getDeliveredAt() != null ? order.getDeliveredAt() : LocalDateTime.now();
        loyaltyTransactionRepository.save(LoyaltyTransactionEntity.builder()
                .account(saved)
                .type(LoyaltyTransactionType.EARN)
                .points(points)
                .remainingPoints(points)
                .expiresAt(earnedAt.plus(pointsValidity))
                .occurredAt(earnedAt)
                .order(order)
                .build());
        log.info("Loyalty: {} point(s) credited for delivered order {} (balance {})", points, order.getUuid(), saved.getBalance());
        return points;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int expireLot(final Long lotId, final LocalDateTime now) {
        final Optional<LoyaltyTransactionEntity> found = loyaltyTransactionRepository.findById(lotId);
        if (found.isEmpty()) {
            return 0;
        }
        final LoyaltyTransactionEntity lot = found.get();
        if (lot.getType() != LoyaltyTransactionType.EARN || lot.getRemainingPoints() == null || lot.getRemainingPoints() <= 0
                || lot.getExpiresAt() == null || lot.getExpiresAt().isAfter(now)) {
            return 0;
        }
        final int expired = lot.getRemainingPoints();
        lot.setRemainingPoints(0);
        loyaltyTransactionRepository.save(lot);

        final LoyaltyAccountEntity account = lot.getAccount();
        account.setBalance(account.getBalance() - expired);
        loyaltyAccountRepository.save(account);

        loyaltyTransactionRepository.save(LoyaltyTransactionEntity.builder()
                .account(account)
                .type(LoyaltyTransactionType.EXPIRE)
                .points(-expired)
                .occurredAt(now)
                .build());
        log.info("Loyalty: {} point(s) of lot {} expired (balance {})", expired, lotId, account.getBalance());
        return expired;
    }

    @Override
    @Transactional(readOnly = true)
    public LoyaltySummaryResponseDto getMySummary(final String keycloakId) {
        final Optional<LoyaltyAccountEntity> account = loyaltyAccountRepository.findByUser_KeycloakId(keycloakId);
        final int available = account.map(LoyaltyAccountEntity::getBalance).orElse(0);

        final List<PendingLoyaltyPointsDto> pendingOrders = orderRepository.findByKeycloakIdAndStatusIn(keycloakId, PENDING_POINTS_STATUSES).stream()
                .map(order -> PendingLoyaltyPointsDto.builder()
                        .orderUuid(order.getUuid())
                        .orderStatus(order.getStatus())
                        .points(LoyaltyPointsUtils.pointsFor(order))
                        .build())
                .filter(pending -> pending.points() > 0)
                .toList();

        final Optional<LoyaltyTransactionEntity> nextLot = account.flatMap(a -> loyaltyTransactionRepository
                .findFirstByAccountAndTypeAndRemainingPointsGreaterThanOrderByExpiresAtAsc(a, LoyaltyTransactionType.EARN, 0));

        final List<LoyaltyTierResponseDto> tiers = getTiers();
        return LoyaltySummaryResponseDto.builder()
                .availablePoints(available)
                .pendingPoints(pendingOrders.stream().mapToInt(PendingLoyaltyPointsDto::points).sum())
                .pendingOrders(pendingOrders)
                .nextExpiringPoints(nextLot.map(LoyaltyTransactionEntity::getRemainingPoints).orElse(0))
                .nextExpirationAt(nextLot.map(LoyaltyTransactionEntity::getExpiresAt).orElse(null))
                .unlockedTierKeys(tiers.stream().filter(tier -> tier.requiredPoints() <= available).map(LoyaltyTierResponseDto::tierKey).toList())
                .tiers(tiers)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<LoyaltyTransactionResponseDto> getMyHistory(final String keycloakId, final Pageable pageable) {
        return loyaltyTransactionRepository.findByAccount_User_KeycloakId(keycloakId, pageable).map(LoyaltyServiceImp::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public List<LoyaltyTierResponseDto> getTiers() {
        return loyaltyTierRepository.findByActiveTrueOrderByRequiredPointsAsc().stream().map(LoyaltyServiceImp::toResponse).toList();
    }

    private static LoyaltyTierResponseDto toResponse(final LoyaltyTierEntity tier) {
        return LoyaltyTierResponseDto.builder()
                .tierKey(tier.getTierKey())
                .label(tier.getLabel())
                .requiredPoints(tier.getRequiredPoints())
                .percentage(tier.getPercentage())
                .fixedAmount(tier.getFixedAmount())
                .minOrderAmount(tier.getMinOrderAmount())
                .maxDiscountAmount(tier.getMaxDiscountAmount())
                .freeShipping(tier.isFreeShipping())
                .build();
    }

    private static LoyaltyTransactionResponseDto toResponse(final LoyaltyTransactionEntity transaction) {
        return LoyaltyTransactionResponseDto.builder()
                .uuid(transaction.getUuid())
                .type(transaction.getType())
                .points(transaction.getPoints())
                .occurredAt(transaction.getOccurredAt())
                .expiresAt(transaction.getExpiresAt())
                .remainingPoints(transaction.getRemainingPoints())
                .orderUuid(transaction.getOrder() != null ? transaction.getOrder().getUuid() : null)
                .tierKey(transaction.getTierKey())
                .build();
    }
}
