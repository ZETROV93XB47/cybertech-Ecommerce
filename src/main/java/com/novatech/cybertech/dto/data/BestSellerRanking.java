package com.novatech.cybertech.dto.data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * Cached best-seller ranking: the ids of the top products by units sold, best first, and the
 * number of products at the time of the ranking (total of the best-seller pages). Ids rather than
 * products so the cache entry stays small and serialises safely (a Spring {@code Page} does not
 * round-trip through JSON); the products are read fresh by id on every call.
 */
public record BestSellerRanking(List<Long> productIds, long totalProducts) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
