package com.novatech.cybertech.config;

import com.novatech.cybertech.entities.LoyaltyTierEntity;
import com.novatech.cybertech.repositories.LoyaltyTierRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoyaltyTierInitializerTest {

    @Mock private LoyaltyTierRepository loyaltyTierRepository;

    @InjectMocks
    private LoyaltyTierInitializer initializer;

    @Test
    void seedsTheFiveTiersFrom500To10000_onlyWhenMissing() {
        when(loyaltyTierRepository.findByTierKey(anyString())).thenReturn(Optional.empty());
        when(loyaltyTierRepository.findByTierKey("SILVER")).thenReturn(Optional.of(LoyaltyTierEntity.builder().tierKey("SILVER").build()));

        initializer.run(null);

        final ArgumentCaptor<LoyaltyTierEntity> saved = ArgumentCaptor.forClass(LoyaltyTierEntity.class);
        verify(loyaltyTierRepository, times(4)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(LoyaltyTierEntity::getTierKey).containsExactly("BRONZE", "GOLD", "PLATINUM", "DIAMOND");
        assertThat(saved.getAllValues()).extracting(LoyaltyTierEntity::getRequiredPoints).containsExactly(500, 2_500, 5_000, 10_000);
        assertThat(saved.getAllValues()).allMatch(LoyaltyTierEntity::isActive);
        final LoyaltyTierEntity diamond = saved.getAllValues().get(3);
        assertThat(diamond.isFreeShipping()).isTrue();
        assertThat(diamond.getPercentage()).isEqualByComparingTo("10");
        final LoyaltyTierEntity gold = saved.getAllValues().get(1);
        assertThat(gold.getFixedAmount()).isEqualByComparingTo("25");
        assertThat(gold.getMinOrderAmount()).isEqualByComparingTo("100");
    }
}
