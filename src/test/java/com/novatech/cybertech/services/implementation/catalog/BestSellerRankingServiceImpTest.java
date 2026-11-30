package com.novatech.cybertech.services.implementation.catalog;

import com.novatech.cybertech.dto.data.BestSellerRanking;
import com.novatech.cybertech.repositories.ProductRepository;
import com.novatech.cybertech.services.core.BestSellerRankingService;
import com.novatech.cybertech.services.implementation.BestSellerRankingServiceImp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;

import static com.novatech.cybertech.constants.CyberTechAppConstants.BEST_SELLERS_CACHE;
import static com.novatech.cybertech.constants.CyberTechAppConstants.SOLD_ORDER_STATUSES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link BestSellerRankingServiceImp} behind the real Spring cache proxy (in-memory cache manager
 * instead of Redis — the Redis serialisation of {@link BestSellerRanking} is covered by
 * {@code RedisConfigCacheSerializationTest}).
 */
@SpringJUnitConfig(BestSellerRankingServiceImpTest.CachingConfig.class)
@TestPropertySource(properties = "cybertech.best-sellers.cache.size=" + BestSellerRankingServiceImpTest.RANKING_SIZE)
class BestSellerRankingServiceImpTest {

    static final int RANKING_SIZE = 3;

    @Configuration
    @EnableCaching
    @Import(BestSellerRankingServiceImp.class)
    static class CachingConfig {
        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager(BEST_SELLERS_CACHE);
        }
    }

    @MockitoBean
    private ProductRepository productRepository;

    @Autowired
    private BestSellerRankingService service;

    @Autowired
    private CacheManager cacheManager;

    @BeforeEach
    void setUp() {
        cacheManager.getCache(BEST_SELLERS_CACHE).clear();
        clearInvocations(productRepository);
    }

    @Test
    @DisplayName("ranks the top cache.size products of sold orders only; ids and product count kept")
    void ranksSoldOrdersOnly() {
        when(productRepository.findBestSellerIds(SOLD_ORDER_STATUSES, PageRequest.of(0, RANKING_SIZE)))
                .thenReturn(new PageImpl<>(List.of(9L, 4L, 1L), PageRequest.of(0, RANKING_SIZE), 2179));

        assertThat(service.getTopRanking()).isEqualTo(new BestSellerRanking(List.of(9L, 4L, 1L), 2179));
    }

    @Test
    @DisplayName("second call is a cache hit: the aggregate query runs once")
    void secondCallServedFromCache() {
        when(productRepository.findBestSellerIds(any(), any())).thenReturn(new PageImpl<>(List.of(1L)));

        final BestSellerRanking first = service.getTopRanking();
        final BestSellerRanking second = service.getTopRanking();

        assertThat(second).isEqualTo(first);
        verify(productRepository, times(1)).findBestSellerIds(any(), any());
        assertThat(cacheManager.getCache(BEST_SELLERS_CACHE).get("top", BestSellerRanking.class)).isEqualTo(first);
    }
}
