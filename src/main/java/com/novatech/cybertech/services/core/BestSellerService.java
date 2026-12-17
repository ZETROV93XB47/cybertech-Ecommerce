package com.novatech.cybertech.services.core;

import com.novatech.cybertech.entities.ProductEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

/**
 * Products ranked by units sold (orders paid, being shipped, shipped or delivered only); the
 * products never sold come last. Served from the cached ranking ({@link BestSellerRankingService})
 * when the page is inside it, otherwise ranked by the database.
 */
public interface BestSellerService {

    /** One page of best sellers (the Pageable's sort is ignored: the order is the sales rank). */
    Page<ProductEntity> getBestSellers(Pageable pageable);

    /** The {@code count} best sellers, best first. */
    List<ProductEntity> getTopBestSellers(int count);
}
