package com.novatech.cybertech.services.core;

import com.novatech.cybertech.dto.data.BestSellerRanking;

/**
 * Best-seller ranking, cached in Redis for a short TTL: computed from the order items of sold
 * orders on every miss. Separate bean from {@link BestSellerService} so the cached call goes
 * through the Spring proxy (a {@code @Cacheable} method called from its own bean is not cached).
 */
public interface BestSellerRankingService {

    /** The top {@code cybertech.best-sellers.cache.size} product ids, best first. */
    BestSellerRanking getTopRanking();
}
