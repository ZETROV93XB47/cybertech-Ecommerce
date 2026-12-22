package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.LoyaltyRedemptionLotEntity;
import com.novatech.cybertech.repositories.LoyaltyRedemptionLotRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import com.novatech.cybertech.dto.data.DiscountContext;
import com.novatech.cybertech.dto.data.LoyaltyReward;
import com.novatech.cybertech.dto.response.order.PriceCalculationResultDto;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.entities.enums.DiscountCalculationType;
import com.novatech.cybertech.exceptions.InsufficientLoyaltyPointsException;
import com.novatech.cybertech.exceptions.LoyaltyRewardMinimumNotReachedException;
import com.novatech.cybertech.exceptions.LoyaltyRewardNotCombinableException;
import com.novatech.cybertech.exceptions.LoyaltyTierNotFoundException;
import static com.novatech.cybertech.constants.CyberTechAppConstants.LOYALTY_REWARD_DISCOUNT_KEY_PREFIX;
import static com.novatech.cybertech.constants.CyberTechAppConstants.NO_DISCOUNT_KEY;
import com.novatech.cybertech.dto.response.loyalty.LoyaltySummaryResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTierResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTransactionResponseDto;
import com.novatech.cybertech.dto.response.loyalty.PendingLoyaltyPointsDto;
import com.novatech.cybertech.entities.LoyaltyAccountEntity;
import com.novatech.cybertech.entities.LoyaltyTierEntity;
import com.novatech.cybertech.entities.LoyaltyTransactionEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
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

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class LoyaltyServiceImp implements LoyaltyService {

    /** Paid, not delivered yet: their points are pending. A cancellation drops them by itself. */
    private static final Set<OrderStatus> PENDING_POINTS_STATUSES =
            EnumSet.of(OrderStatus.PAID, OrderStatus.AWAITING_SHIPPING, OrderStatus.SHIPPED);

    /** History line of a RETURN movement: return uuid, points due, points removed. */
    private static final String RETURN_DESCRIPTION = "Retour %s : %d point(s) à retirer, %d retiré(s)";
    /** Same, when the balance could not cover everything: plus the points not taken back. */
    private static final String RETURN_SHORTFALL_DESCRIPTION = RETURN_DESCRIPTION + ", %d non retiré(s) (solde insuffisant)";

    private final LoyaltyAccountRepository loyaltyAccountRepository;
    private final LoyaltyTransactionRepository loyaltyTransactionRepository;
    private final LoyaltyTierRepository loyaltyTierRepository;
    private final OrderRepository orderRepository;
    private final LoyaltyRedemptionLotRepository loyaltyRedemptionLotRepository;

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
        if (lot.getRemainingPoints() == null || lot.getRemainingPoints() <= 0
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
                .findFirstByAccountAndRemainingPointsGreaterThanOrderByExpiresAtAsc(a, 0));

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

    @Override
    @Transactional
    public LoyaltyReward resolveReward(final UserEntity user, final String loyaltyTierKey, final String discountKey) {
        if (loyaltyTierKey == null || loyaltyTierKey.isBlank()) {
            return null;
        }
        if (!NO_DISCOUNT_KEY.equals(discountKey)) {
            throw new LoyaltyRewardNotCombinableException(
                    "A loyalty reward cannot be combined with the discount campaign " + discountKey + ": use " + NO_DISCOUNT_KEY);
        }
        final LoyaltyTierEntity tier = loyaltyTierRepository.findByTierKey(loyaltyTierKey)
                .filter(LoyaltyTierEntity::isActive)
                .orElseThrow(() -> new LoyaltyTierNotFoundException("No active loyalty tier " + loyaltyTierKey));
        final int available = loyaltyAccountRepository.findByUser_Id(user.getId()).map(LoyaltyAccountEntity::getBalance).orElse(0);
        if (available < tier.getRequiredPoints()) {
            throw new InsufficientLoyaltyPointsException(insufficientPointsMessage(tier.getTierKey(), tier.getRequiredPoints(), available));
        }
        return new LoyaltyReward(tier.getTierKey(), tier.getRequiredPoints(), toTerms(tier));
    }

    @Override
    public void checkRewardApplicable(final LoyaltyReward reward, final PriceCalculationResultDto price) {
        if (reward == null || reward.terms().minOrderAmount() == null) {
            return;
        }
        if (price.getBaseAmount().compareTo(reward.terms().minOrderAmount()) < 0) {
            throw new LoyaltyRewardMinimumNotReachedException("Reward " + reward.tierKey() + " needs a products subtotal of at least "
                    + reward.terms().minOrderAmount() + ", the cart is " + price.getBaseAmount());
        }
    }

    @Override
    @Transactional
    public int redeem(final OrderEntity order) {
        final Integer cost = order.getLoyaltyPointsSpent();
        if (order.getLoyaltyTierKey() == null || cost == null || cost <= 0) {
            return 0;
        }
        final LoyaltyAccountEntity account = loyaltyAccountRepository.findByUser_Id(order.getUserEntity().getId()).orElse(null);
        final int available = account != null ? account.getBalance() : 0;
        if (account == null || available < cost) {
            throw new InsufficientLoyaltyPointsException(insufficientPointsMessage(order.getLoyaltyTierKey(), cost, available));
        }

        // Oldest-expiring lots first; each lot gives what it holds until the cost is covered.
        final List<LoyaltyTransactionEntity> lots =
                loyaltyTransactionRepository.findByAccountAndRemainingPointsGreaterThanOrderByExpiresAtAscIdAsc(account, 0);
        int left = cost;
        // Lot -> points taken from it, in spending order: recorded so a cancellation gives them back.
        final Map<LoyaltyTransactionEntity, Integer> taken = new LinkedHashMap<>();
        for (final LoyaltyTransactionEntity lot : lots) {
            if (left == 0) {
                break;
            }
            final int fromLot = Math.min(left, lot.getRemainingPoints());
            lot.setRemainingPoints(lot.getRemainingPoints() - fromLot);
            taken.put(lot, fromLot);
            left -= fromLot;
        }
        if (left > 0) {
            // Balance and lots disagree: refuse rather than spend points that do not exist.
            throw new IllegalStateException("Loyalty account " + account.getId() + " has a balance of " + account.getBalance()
                    + " but only " + (cost - left) + " point(s) in its lots");
        }
        loyaltyTransactionRepository.saveAll(List.copyOf(taken.keySet()));
        account.setBalance(account.getBalance() - cost);
        loyaltyAccountRepository.save(account);

        final LoyaltyTransactionEntity redemption = LoyaltyTransactionEntity.builder()
                .account(account)
                .type(LoyaltyTransactionType.REDEEM)
                .points(-cost)
                .occurredAt(LocalDateTime.now())
                .order(order)
                .tierKey(order.getLoyaltyTierKey())
                .build();
        loyaltyTransactionRepository.save(redemption);
        loyaltyRedemptionLotRepository.saveAll(taken.entrySet().stream()
                .map(entry -> LoyaltyRedemptionLotEntity.builder().redemption(redemption).lot(entry.getKey()).points(entry.getValue()).build())
                .toList());
        log.info("Loyalty: {} point(s) spent on reward {} for order {} (balance {})", cost, order.getLoyaltyTierKey(), order.getUuid(), account.getBalance());
        return cost;
    }

    @Override
    @Transactional
    public int restoreRedeemedPoints(final OrderEntity order) {
        if (order.getId() == null) {
            return 0;
        }
        final Optional<LoyaltyTransactionEntity> redeemed = loyaltyTransactionRepository.findByOrder_IdAndType(order.getId(), LoyaltyTransactionType.REDEEM);
        if (redeemed.isEmpty() || loyaltyTransactionRepository.existsByOrder_IdAndType(order.getId(), LoyaltyTransactionType.REDEEM_CANCELED)) {
            return 0;
        }
        // Back to the lots they came from, which keep their expiry date. Points of a lot that has
        // expired in the meantime are not given back: they would have expired anyway.
        final LocalDateTime now = LocalDateTime.now();
        final Map<Boolean, List<LoyaltyRedemptionLotEntity>> byStillValid = loyaltyRedemptionLotRepository
                .findByRedemption(redeemed.get()).stream()
                .collect(Collectors.partitioningBy(taken -> taken.getLot().getExpiresAt() != null && taken.getLot().getExpiresAt().isAfter(now)));
        byStillValid.get(true).forEach(taken -> taken.getLot().setRemainingPoints(taken.getLot().getRemainingPoints() + taken.getPoints()));
        loyaltyTransactionRepository.saveAll(byStillValid.get(true).stream().map(LoyaltyRedemptionLotEntity::getLot).toList());
        final int points = byStillValid.get(true).stream().mapToInt(LoyaltyRedemptionLotEntity::getPoints).sum();
        final int lapsed = byStillValid.get(false).stream().mapToInt(LoyaltyRedemptionLotEntity::getPoints).sum();

        final LoyaltyAccountEntity account = redeemed.get().getAccount();
        account.setBalance(account.getBalance() + points);
        loyaltyAccountRepository.save(account);

        // History line only (no lot of its own), written even with 0 points: it marks the order done.
        loyaltyTransactionRepository.save(LoyaltyTransactionEntity.builder()
                .account(account)
                .type(LoyaltyTransactionType.REDEEM_CANCELED)
                .points(points)
                .occurredAt(now)
                .order(order)
                .tierKey(redeemed.get().getTierKey())
                .build());
        log.info("Loyalty: {} point(s) of reward {} given back for order {} ({}), {} expired in the meantime (balance {})",
                points, redeemed.get().getTierKey(), order.getUuid(), order.getStatus(), lapsed, account.getBalance());
        return points;
    }

    @Override
    @Transactional
    public void releaseOrder(final OrderEntity order) {
        if (order.getId() == null) {
            return;
        }
        restoreRedeemedPoints(order);
        loyaltyTransactionRepository.detachOrder(order.getId());
    }

    @Override
    @Transactional
    public int removeReturnedPoints(final ReturnRequestEntity returnRequest, final BigDecimal productsRefundedBefore) {
        final OrderEntity order = returnRequest.getOrder();
        final Optional<LoyaltyTransactionEntity> earned = loyaltyTransactionRepository.findByOrder_IdAndType(order.getId(), LoyaltyTransactionType.EARN);
        if (earned.isEmpty()) {
            log.info("Loyalty: order {} never had its points credited, nothing to take back for return {}", order.getUuid(), returnRequest.getUuid());
            return 0;
        }
        if (loyaltyTransactionRepository.existsByReturnRequest_Id(returnRequest.getId())) {
            log.info("Loyalty: points of return {} already taken back", returnRequest.getUuid());
            return 0;
        }
        final BigDecimal productsRefunded = returnRequest.getRefundAmount()
                .subtract(returnRequest.getRefundShippingAmount() != null ? returnRequest.getRefundShippingAmount() : BigDecimal.ZERO);
        final int due = LoyaltyPointsUtils.pointsForReturn(earned.get().getPoints(), productsRefundedBefore, productsRefunded, returnRequest.isTotalReturn());
        if (due <= 0) {
            return 0;
        }

        // Same order as a redemption: the lots that expire first. Never below 0.
        final LoyaltyAccountEntity account = earned.get().getAccount();
        int left = Math.min(due, Math.max(account.getBalance(), 0));
        final List<LoyaltyTransactionEntity> touched = new ArrayList<>();
        for (final LoyaltyTransactionEntity lot : loyaltyTransactionRepository.findByAccountAndRemainingPointsGreaterThanOrderByExpiresAtAscIdAsc(account, 0)) {
            if (left == 0) {
                break;
            }
            final int fromLot = Math.min(left, lot.getRemainingPoints());
            lot.setRemainingPoints(lot.getRemainingPoints() - fromLot);
            touched.add(lot);
            left -= fromLot;
        }
        loyaltyTransactionRepository.saveAll(touched);
        final int removed = Math.min(due, Math.max(account.getBalance(), 0)) - left;
        account.setBalance(account.getBalance() - removed);
        loyaltyAccountRepository.save(account);

        final int shortfall = due - removed;
        loyaltyTransactionRepository.save(LoyaltyTransactionEntity.builder()
                .account(account)
                .type(LoyaltyTransactionType.RETURN)
                .points(-removed)
                .occurredAt(LocalDateTime.now())
                .returnRequest(returnRequest)
                .description(shortfall > 0
                        ? RETURN_SHORTFALL_DESCRIPTION.formatted(returnRequest.getUuid(), due, removed, shortfall)
                        : RETURN_DESCRIPTION.formatted(returnRequest.getUuid(), due, removed))
                .build());
        if (shortfall > 0) {
            log.warn("Loyalty: return {} of order {} should take back {} point(s), only {} available: {} not taken back (balance {})",
                    returnRequest.getUuid(), order.getUuid(), due, removed, shortfall, account.getBalance());
        } else {
            log.info("Loyalty: {} point(s) taken back for return {} of order {} (balance {})",
                    removed, returnRequest.getUuid(), order.getUuid(), account.getBalance());
        }
        return removed;
    }

    private static String insufficientPointsMessage(final String tierKey, final int cost, final int available) {
        return "Reward " + tierKey + " costs " + cost + " point(s), " + available + " available";
    }

    /** Discount terms of a tier, priced like a campaign with discountKey LOYALTY_<tierKey>. */
    private static DiscountContext toTerms(final LoyaltyTierEntity tier) {
        final DiscountCalculationType type;
        if (tier.getPercentage() != null) {
            type = DiscountCalculationType.PERCENTAGE;
        } else if (tier.getFixedAmount() != null) {
            type = DiscountCalculationType.FIXED_AMOUNT;
        } else {
            type = DiscountCalculationType.NONE;
        }
        return DiscountContext.builder()
                .discountKey(LOYALTY_REWARD_DISCOUNT_KEY_PREFIX + tier.getTierKey())
                .calculationType(type)
                .percentage(tier.getPercentage())
                .fixedAmount(tier.getFixedAmount())
                .minOrderAmount(tier.getMinOrderAmount())
                .maxDiscountAmount(tier.getMaxDiscountAmount())
                .freeShipping(tier.isFreeShipping())
                .build();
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
                .orderUuid(orderUuidOf(transaction))
                .tierKey(transaction.getTierKey())
                .description(transaction.getDescription())
                .build();
    }

    /** The order of the movement; for a RETURN movement (no order of its own), the order of its return. */
    private static UUID orderUuidOf(final LoyaltyTransactionEntity transaction) {
        if (transaction.getOrder() != null) {
            return transaction.getOrder().getUuid();
        }
        return transaction.getReturnRequest() != null && transaction.getReturnRequest().getOrder() != null
                ? transaction.getReturnRequest().getOrder().getUuid()
                : null;
    }
}
