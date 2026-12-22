package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.data.BestSellerRanking;
import com.novatech.cybertech.repositories.ProductRepository;
import com.novatech.cybertech.services.core.BestSellerRankingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.novatech.cybertech.constants.CyberTechAppConstants.BEST_SELLERS_CACHE;
import static com.novatech.cybertech.constants.CyberTechAppConstants.SOLD_ORDER_STATUSES;

/**
 * Ranks the products by units sold with one aggregate query over the order items, then caches
 * the top ids ({@code bestSellers::top}, TTL {@code cybertech.best-sellers.cache.ttl-seconds},
 * see {@code RedisConfig}): the home page, the recommendation fallback and the e-mail digest no
 * longer recompute it on every call. A sale shows up in the ranking within one TTL.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BestSellerRankingServiceImp implements BestSellerRankingService {

    private final ProductRepository productRepository;

    @Value("${cybertech.best-sellers.cache.size:100}")
    private int rankingSize;

    @Override
    @Transactional(readOnly = true)
    @Cacheable(value = BEST_SELLERS_CACHE, key = "'top'")
    public BestSellerRanking getTopRanking() {
        final Page<Long> ranked = productRepository.findBestSellerIds(SOLD_ORDER_STATUSES, PageRequest.of(0, rankingSize));
        log.debug("Best-seller ranking recomputed: top {} of {} product(s)", ranked.getNumberOfElements(), ranked.getTotalElements());
        return new BestSellerRanking(List.copyOf(ranked.getContent()), ranked.getTotalElements());
    }
}
