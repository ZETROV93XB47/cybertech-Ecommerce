package com.novatech.cybertech.integration.product;

import com.novatech.cybertech.TestcontainersConfiguration;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.ProductEntity;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.OrderItemEntityBuilder;
import com.novatech.cybertech.fixtures.builders.ProductEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.fixtures.support.TestDataCleaner;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.ProductRepository;
import com.novatech.cybertech.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static com.novatech.cybertech.constants.CyberTechAppConstants.BEST_SELLERS_CACHE;
import static org.hamcrest.Matchers.contains;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /product/best-sellers} on real MySQL + Redis: only the units of sold orders
 * (PAID..DELIVERED) rank a product, products never sold come last in id order, and the ranking
 * is served from the {@code bestSellers} Redis cache until it expires. Same context as
 * {@code LoyaltyFlowIT} (no extra beans), so no new Testcontainers context.
 */
@Testcontainers
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("BestSellersFlowIT — sold orders only, unsold last, Redis-cached ranking")
class BestSellersFlowIT {

    private static final String BEST_SELLERS_ENDPOINT = "/api/v1/services/product/best-sellers";
    private static final String CONTENT_UUIDS = "$.content[*].uuid";

    @Autowired private MockMvc mockMvc;
    @Autowired private ProductRepository productRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private TestDataCleaner testDataCleaner;
    @Autowired private CacheManager cacheManager;
    @Autowired private TransactionTemplate transactionTemplate;

    private UserEntity user;
    private ProductEntity delivered;
    private ProductEntity paidAndCanceled;
    private ProductEntity canceledOnly;
    private ProductEntity neverOrdered;

    @BeforeEach
    void seed() {
        testDataCleaner.wipe();
        user = userRepository.save(UserEntityBuilder.aValidUserBuilder()
                .keycloakId("kc-best-" + UUID.randomUUID()).email("best+" + UUID.randomUUID() + "@example.com").build());

        delivered = saveProduct("Laptop");
        paidAndCanceled = saveProduct("Keyboard");
        canceledOnly = saveProduct("Monitor");
        neverOrdered = saveProduct("Phone");

        saveOrder(OrderStatus.DELIVERED, delivered, 1);
        saveOrder(OrderStatus.PAID, paidAndCanceled, 2);
        saveOrder(OrderStatus.CANCELED, paidAndCanceled, 10);
        saveOrder(OrderStatus.CANCELED, canceledOnly, 50);
        saveOrder(OrderStatus.REFUNDED, canceledOnly, 50);
        saveOrder(OrderStatus.AWAITING_PAYMENT, canceledOnly, 50);
    }

    @Test
    @DisplayName("canceled / refunded / unpaid orders do not count; unsold products last, by id")
    void ranksSoldUnitsOnly() throws Exception {
        bestSellers()
                .andExpect(jsonPath(CONTENT_UUIDS, contains(
                        paidAndCanceled.getUuid().toString(),
                        delivered.getUuid().toString(),
                        canceledOnly.getUuid().toString(),
                        neverOrdered.getUuid().toString())))
                .andExpect(jsonPath("$.page.totalElements").value(4));
    }

    @Test
    @DisplayName("ranking cached in Redis: a new sale shows up once the cache entry is gone, pages slice the cached ranking")
    void rankingServedFromCache() throws Exception {
        bestSellers();
        saveOrder(OrderStatus.SHIPPED, neverOrdered, 100);

        // Cache hit: the ranking computed before the sale.
        bestSellers().andExpect(jsonPath("$.content[0].uuid").value(paidAndCanceled.getUuid().toString()));

        cacheManager.getCache(BEST_SELLERS_CACHE).invalidate();
        bestSellers().andExpect(jsonPath("$.content[0].uuid").value(neverOrdered.getUuid().toString()));

        mockMvc.perform(get(BEST_SELLERS_ENDPOINT).param("page", "1").param("size", "2").accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath(CONTENT_UUIDS, contains(delivered.getUuid().toString(), canceledOnly.getUuid().toString())))
                .andExpect(jsonPath("$.page.totalElements").value(4));
    }

    // ---------------------------------------------------------------------------------

    private ResultActions bestSellers() throws Exception {
        return mockMvc.perform(get(BEST_SELLERS_ENDPOINT).accept(APPLICATION_JSON))
                .andExpect(status().isOk());
    }

    private ProductEntity saveProduct(final String name) {
        return productRepository.save(ProductEntityBuilder.aValidProductBuilder()
                .name(name + " " + UUID.randomUUID()).stock(5).reservedStock(0).build());
    }

    private void saveOrder(final OrderStatus status, final ProductEntity product, final int quantity) {
        // Managed user and product (read in the transaction): the item cascades PERSIST to its product.
        transactionTemplate.executeWithoutResult(tx -> {
            final OrderEntity order = OrderEntityBuilder.aValidOrderBuilder()
                    .userEntity(userRepository.findById(user.getId()).orElseThrow()).status(status).build();
            order.getOrderItemEntities().add(OrderItemEntityBuilder.aValidOrderItemBuilder().orderEntity(order)
                    .productEntity(productRepository.findById(product.getId()).orElseThrow()).quantity(quantity).build());
            orderRepository.save(order);
        });
    }
}
