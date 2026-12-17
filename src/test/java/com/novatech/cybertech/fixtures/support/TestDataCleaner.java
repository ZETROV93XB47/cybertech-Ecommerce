package com.novatech.cybertech.fixtures.support;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

import static com.novatech.cybertech.constants.CyberTechAppConstants.BEST_SELLERS_CACHE;

/**
 * Utility component that wipes MySQL tables between integration tests.
 *
 * <p>Each statement is wrapped in its own try/catch so the cleaner is harmless when running under
 * a profile that doesn't have all tables (e.g. an H2-only sub-profile). The H2 dialect rejects
 * {@code SET FOREIGN_KEY_CHECKS}, hence the per-statement isolation.
 *
 * <p>Also clears the best-seller ranking cache: it holds product ids, which the wipe invalidates
 * (the Redis container outlives the test, the ranking would point at products of a former test).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestDataCleaner {

    private static final List<String> TABLES = List.of(
            "paymentTable",
            "storeCreditTable",
            "creditNoteTable",
            "invoiceTable",
            "returnItemTable",
            "returnRequestTable",
            "orderItemTable",
            "stockTable",
            "cartItemTable",
            "cartTable",
            "wishlistTable",
            "reviewTable",
            "orderTable",
            "bankCardTable",
            "notificationTable",
            "keycloak_outbox",
            "stockAlertTable",
            "recommendationTable",
            "loyaltyRedemptionLotTable",
            "loyaltyTransactionTable",
            "loyaltyAccountTable",
            "productTable",
            "userTable"
    );

    private final JdbcTemplate jdbcTemplate;
    private final ObjectProvider<CacheManager> cacheManager;

    public void wipe() {
        executeSilently("SET FOREIGN_KEY_CHECKS=0");

        TABLES.forEach(table -> executeSilently("TRUNCATE TABLE " + table));

        executeSilently("SET FOREIGN_KEY_CHECKS=1");

        clearBestSellersCache();
    }

    private void clearBestSellersCache() {
        try {
            Optional.ofNullable(cacheManager.getIfAvailable())
                    .map(manager -> manager.getCache(BEST_SELLERS_CACHE))
                    .ifPresent(Cache::invalidate);
        } catch (final RuntimeException e) {
            log.debug("Skipped clearing cache [{}]: {}", BEST_SELLERS_CACHE, e.getMessage());
        }
    }

    private void executeSilently(final String sql) {
        try {
            jdbcTemplate.execute(sql);
        } catch (final RuntimeException e) {
            log.debug("Skipped cleanup statement [{}]: {}", sql, e.getMessage());
        }
    }
}
