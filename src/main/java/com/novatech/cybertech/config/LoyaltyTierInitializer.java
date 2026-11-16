package com.novatech.cybertech.config;

import com.novatech.cybertech.entities.LoyaltyTierEntity;
import com.novatech.cybertech.repositories.LoyaltyTierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * Seeds the five starter loyalty tiers when missing (same approach as
 * {@link DiscountCampaignInitializer}): an existing tier, possibly edited in the database, is
 * never overwritten.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LoyaltyTierInitializer implements ApplicationRunner {

    private static final List<LoyaltyTierEntity> STARTER_TIERS = List.of(
            tier("BRONZE", "Bronze : -5 %", 500, new BigDecimal("5.00"), null, null, false),
            tier("SILVER", "Argent : -7 %", 1_000, new BigDecimal("7.00"), null, null, false),
            tier("GOLD", "Or : bon de 25 € dès 100 € d'achat", 2_500, null, new BigDecimal("25.00"), new BigDecimal("100.00"), false),
            tier("PLATINUM", "Platine : -8 % et livraison offerte", 5_000, new BigDecimal("8.00"), null, null, true),
            tier("DIAMOND", "Diamant : -10 % et livraison offerte", 10_000, new BigDecimal("10.00"), null, null, true));

    private final LoyaltyTierRepository loyaltyTierRepository;

    @Override
    public void run(final ApplicationArguments args) {
        STARTER_TIERS.stream()
                .filter(starter -> loyaltyTierRepository.findByTierKey(starter.getTierKey()).isEmpty())
                .forEach(starter -> {
                    loyaltyTierRepository.save(copy(starter));
                    log.info("Seeded missing loyalty tier {}", starter.getTierKey());
                });
    }

    private static LoyaltyTierEntity tier(final String key, final String label, final int requiredPoints, final BigDecimal percentage,
                                          final BigDecimal fixedAmount, final BigDecimal minOrderAmount, final boolean freeShipping) {
        return LoyaltyTierEntity.builder()
                .tierKey(key)
                .label(label)
                .requiredPoints(requiredPoints)
                .percentage(percentage)
                .fixedAmount(fixedAmount)
                .minOrderAmount(minOrderAmount)
                .freeShipping(freeShipping)
                .active(true)
                .build();
    }

    // A fresh instance per save: the static templates must never become managed entities.
    private static LoyaltyTierEntity copy(final LoyaltyTierEntity starter) {
        return tier(starter.getTierKey(), starter.getLabel(), starter.getRequiredPoints(), starter.getPercentage(),
                starter.getFixedAmount(), starter.getMinOrderAmount(), starter.isFreeShipping());
    }
}
