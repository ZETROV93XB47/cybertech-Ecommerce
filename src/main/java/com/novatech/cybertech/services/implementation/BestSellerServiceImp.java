package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.data.BestSellerRanking;
import com.novatech.cybertech.entities.ProductEntity;
import com.novatech.cybertech.repositories.ProductRepository;
import com.novatech.cybertech.services.core.BestSellerRankingService;
import com.novatech.cybertech.services.core.BestSellerService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.novatech.cybertech.constants.CyberTechAppConstants.SOLD_ORDER_STATUSES;

/**
 * Builds the best-seller pages from the cached ranking ({@link BestSellerRankingService}): a page
 * inside the ranking costs one primary-key read of its products. A page past the ranking (rare:
 * deep pagination) is ranked by the database directly. Products deleted since the ranking was
 * cached are skipped.
 */
@Service
@RequiredArgsConstructor
public class BestSellerServiceImp implements BestSellerService {

    private final BestSellerRankingService bestSellerRankingService;
    private final ProductRepository productRepository;

    @Override
    @Transactional(readOnly = true)
    public Page<ProductEntity> getBestSellers(final Pageable pageable) {
        final BestSellerRanking ranking = bestSellerRankingService.getTopRanking();
        final List<Long> rankedIds = ranking.productIds();
        final long pageEnd = pageable.getOffset() + pageable.getPageSize();

        // The cached ranking covers the page, or it already holds every product.
        if (pageEnd <= rankedIds.size() || rankedIds.size() >= ranking.totalProducts()) {
            final int from = (int) Math.min(pageable.getOffset(), rankedIds.size());
            final int to = (int) Math.min(pageEnd, rankedIds.size());
            return new PageImpl<>(findInOrder(rankedIds.subList(from, to)), pageable, ranking.totalProducts());
        }
        final Page<Long> ids = productRepository.findBestSellerIds(SOLD_ORDER_STATUSES,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        return new PageImpl<>(findInOrder(ids.getContent()), pageable, ids.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProductEntity> getTopBestSellers(final int count) {
        return getBestSellers(PageRequest.of(0, count)).getContent();
    }

    /** The products of {@code ids}, in the order of {@code ids} (an id lookup returns them unordered). */
    private List<ProductEntity> findInOrder(final List<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        final Map<Long, ProductEntity> byId = productRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(ProductEntity::getId, Function.identity()));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }
}
