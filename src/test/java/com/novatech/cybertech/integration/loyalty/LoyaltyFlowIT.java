package com.novatech.cybertech.integration.loyalty;

import com.novatech.cybertech.services.core.LoyaltyService;
import com.novatech.cybertech.entities.LoyaltyAccountEntity;
import com.novatech.cybertech.entities.valueObjects.DiscountTermsSnapshot;
import com.novatech.cybertech.dto.data.LoyaltyReward;
import com.novatech.cybertech.entities.enums.DiscountCalculationType;
import com.novatech.cybertech.exceptions.InsufficientLoyaltyPointsException;
import static com.novatech.cybertech.constants.CyberTechAppConstants.NO_DISCOUNT_KEY;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.novatech.cybertech.TestcontainersConfiguration;
import com.novatech.cybertech.entities.LoyaltyTransactionEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.entities.enums.LoyaltyTransactionType;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.fixtures.support.TestDataCleaner;
import com.novatech.cybertech.repositories.LoyaltyAccountRepository;
import com.novatech.cybertech.repositories.LoyaltyTransactionRepository;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static com.novatech.cybertech.fixtures.support.JwtTestUtils.jwtUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Loyalty points end to end on real MySQL, through the real Spring Batch steps: pending while the
 * order is paid / shipped, available once the delivery step marks it delivered (1 hour after
 * shipping), credited once, expired by the expiry step. Same context as
 * {@code ShipPaidOrdersStepIT} (no extra beans), so no new Testcontainers context.
 */
@Testcontainers
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("LoyaltyFlowIT — pending, delivered, available, expired")
class LoyaltyFlowIT {

    private static final String DELIVER_STEP = "DeliverShippedOrdersTasklet";
    private static final String EXPIRATION_STEP = "LoyaltyPointsExpirationTasklet";
    private static final String ME = "/api/v1/services/loyalty/me";
    private static final String HISTORY = ME + "/history";
    private static final String TIERS = "/api/v1/services/loyalty/tiers";

    @Autowired private MockMvc mockMvc;
    @Autowired private JobRepository jobRepository;
    @Autowired private JobLauncher jobLauncher;
    @Autowired @Qualifier(DELIVER_STEP) private Step deliverStep;
    @Autowired @Qualifier(EXPIRATION_STEP) private Step expirationStep;
    @Autowired private UserRepository userRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private LoyaltyAccountRepository loyaltyAccountRepository;
    @Autowired private LoyaltyTransactionRepository loyaltyTransactionRepository;
    @Autowired private TestDataCleaner testDataCleaner;
    @Autowired private LoyaltyService loyaltyService;

    private UserEntity user;

    @BeforeEach
    void seed() {
        testDataCleaner.wipe();
        user = userRepository.save(UserEntityBuilder.aValidUserBuilder()
                .email("loyalty+" + UUID.randomUUID() + "@example.com")
                .keycloakId("kc-loyalty-" + UUID.randomUUID())
                .build());
    }

    @Test
    @DisplayName("shipped > 1 h ago -> DELIVERED, points available once; paid and recently shipped orders stay pending; canceled earns nothing")
    void deliveredOrderPointsBecomeAvailableOnce() throws Exception {
        final UUID delivered = seedOrder(OrderStatus.SHIPPED, "249.90", "20.00", LocalDateTime.now().minusHours(2));
        final UUID shippedRecently = seedOrder(OrderStatus.SHIPPED, "80.00", "0.00", LocalDateTime.now().minusMinutes(10));
        seedOrder(OrderStatus.PAID, "50.50", null, null);
        seedOrder(OrderStatus.CANCELED, "999.00", null, null);

        // Before the step: everything is pending, nothing available.
        mockMvc.perform(get(ME).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availablePoints").value(0))
                .andExpect(jsonPath("$.pendingPoints").value(229 + 80 + 50))
                .andExpect(jsonPath("$.pendingOrders", hasSize(3)));

        assertStepCompleted(run(deliverStep));

        final OrderEntity deliveredOrder = orderRepository.findByUuid(delivered).orElseThrow();
        assertThat(deliveredOrder.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(deliveredOrder.getDeliveredAt()).isNotNull();
        assertThat(orderRepository.findByUuid(shippedRecently).orElseThrow().getStatus()).isEqualTo(OrderStatus.SHIPPED);

        mockMvc.perform(get(ME).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availablePoints").value(229))
                .andExpect(jsonPath("$.pendingPoints").value(80 + 50))
                .andExpect(jsonPath("$.nextExpiringPoints").value(229))
                .andExpect(jsonPath("$.nextExpirationAt").isNotEmpty())
                .andExpect(jsonPath("$.unlockedTierKeys", hasSize(0)))
                .andExpect(jsonPath("$.tiers", hasSize(5)));

        // A second run (or an overlapping one) never credits the same order twice.
        assertStepCompleted(run(deliverStep));
        assertThat(loyaltyAccountRepository.findByUser_Id(user.getId()).orElseThrow().getBalance()).isEqualTo(229);
        assertThat(loyaltyTransactionRepository.findAll()).singleElement().satisfies(earn -> {
            assertThat(earn.getType()).isEqualTo(LoyaltyTransactionType.EARN);
            assertThat(earn.getExpiresAt()).isAfter(LocalDateTime.now().plusDays(364));
        });

        mockMvc.perform(get(HISTORY).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].type").value("EARN"))
                .andExpect(jsonPath("$.content[0].points").value(229))
                .andExpect(jsonPath("$.content[0].orderUuid").value(delivered.toString()));
    }

    @Test
    @DisplayName("enough points unlock the tiers up to the balance")
    void tiersUnlockedUpToTheBalance() throws Exception {
        seedOrder(OrderStatus.SHIPPED, "1200.00", "0.00", LocalDateTime.now().minusHours(3));

        assertStepCompleted(run(deliverStep));

        mockMvc.perform(get(ME).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availablePoints").value(1200))
                .andExpect(jsonPath("$.unlockedTierKeys", hasSize(2)))
                .andExpect(jsonPath("$.unlockedTierKeys[0]").value("BRONZE"))
                .andExpect(jsonPath("$.unlockedTierKeys[1]").value("SILVER"));
    }

    @Test
    @DisplayName("lot past its expiry date -> expiry step empties it, balance 0, EXPIRE in the history; a second run does nothing")
    void expiredPointsAreRemoved() throws Exception {
        seedOrder(OrderStatus.SHIPPED, "300.00", "0.00", LocalDateTime.now().minusHours(2));
        assertStepCompleted(run(deliverStep));

        final LoyaltyTransactionEntity lot = loyaltyTransactionRepository.findAll().getFirst();
        lot.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        loyaltyTransactionRepository.save(lot);

        assertStepCompleted(run(expirationStep));
        assertStepCompleted(run(expirationStep));

        assertThat(loyaltyAccountRepository.findByUser_Id(user.getId()).orElseThrow().getBalance()).isZero();
        final List<LoyaltyTransactionEntity> movements = loyaltyTransactionRepository.findAll();
        assertThat(movements).extracting(LoyaltyTransactionEntity::getType)
                .containsExactlyInAnyOrder(LoyaltyTransactionType.EARN, LoyaltyTransactionType.EXPIRE);
        assertThat(loyaltyTransactionRepository.findById(lot.getId()).orElseThrow().getRemainingPoints()).isZero();

        mockMvc.perform(get(ME).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.availablePoints").value(0))
                .andExpect(jsonPath("$.nextExpiringPoints").value(0));
        mockMvc.perform(get(HISTORY).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.content[0].type").value("EXPIRE"))
                .andExpect(jsonPath("$.content[0].points").value(-300));
    }

    @Test
    @DisplayName("tiers catalogue is public: five tiers from 500 to 10 000 points, seeded at startup")
    void tiersArePublic() throws Exception {
        mockMvc.perform(get(TIERS).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].tierKey").value("BRONZE"))
                .andExpect(jsonPath("$[0].requiredPoints").value(500))
                .andExpect(jsonPath("$[4].tierKey").value("DIAMOND"))
                .andExpect(jsonPath("$[4].requiredPoints").value(10000))
                .andExpect(jsonPath("$[4].freeShipping").value(true))
                .andExpect(jsonPath("$[4].label", startsWith("Diamant")));
    }

    @Test
    @DisplayName("reward GOLD: oldest lot spent first, terms frozen on the order; cancel gives the points back once to the same lots; the order can then be deleted")
    void rewardSpentThenGivenBackOnCancel() throws Exception {
        final LoyaltyAccountEntity account = loyaltyAccountRepository.save(LoyaltyAccountEntity.builder().user(user).balance(3_000).build());
        final LocalDateTime soon = LocalDateTime.now().plusMonths(1);
        final LoyaltyTransactionEntity older = seedLot(account, 1_000, soon);
        final LoyaltyTransactionEntity newer = seedLot(account, 2_000, soon.plusMonths(6));

        // Terms from the tier seeded at startup; DIAMOND is out of reach.
        final LoyaltyReward reward = loyaltyService.resolveReward(user, "GOLD", NO_DISCOUNT_KEY);
        assertThat(reward.requiredPoints()).isEqualTo(2_500);
        assertThat(reward.terms().discountKey()).isEqualTo("LOYALTY_GOLD");
        assertThat(reward.terms().calculationType()).isEqualTo(DiscountCalculationType.FIXED_AMOUNT);
        assertThat(reward.terms().fixedAmount()).isEqualByComparingTo("25.00");
        assertThat(reward.terms().minOrderAmount()).isEqualByComparingTo("100.00");
        assertThatThrownBy(() -> loyaltyService.resolveReward(user, "DIAMOND", NO_DISCOUNT_KEY))
                .isInstanceOf(InsufficientLoyaltyPointsException.class);

        final OrderEntity order = orderRepository.save(OrderEntityBuilder.aValidOrderBuilder()
                .userEntity(user)
                .status(OrderStatus.AWAITING_PAYMENT)
                .discountKey(reward.terms().discountKey())
                .discountTerms(DiscountTermsSnapshot.from(reward.terms()))
                .loyaltyTierKey(reward.tierKey())
                .loyaltyPointsSpent(reward.requiredPoints())
                .subtotalAmount(new BigDecimal("120.00"))
                .discountAmount(new BigDecimal("25.00"))
                .shippingCost(new BigDecimal("15.00"))
                .build());

        assertThat(loyaltyService.redeem(order)).isEqualTo(2_500);

        assertThat(loyaltyTransactionRepository.findById(older.getId()).orElseThrow().getRemainingPoints()).isZero();
        assertThat(loyaltyTransactionRepository.findById(newer.getId()).orElseThrow().getRemainingPoints()).isEqualTo(500);
        final OrderEntity reloaded = orderRepository.findByUuid(order.getUuid()).orElseThrow();
        assertThat(reloaded.getLoyaltyTierKey()).isEqualTo("GOLD");
        assertThat(reloaded.getLoyaltyPointsSpent()).isEqualTo(2_500);
        assertThat(reloaded.getDiscountTerms().getFreeShipping()).isFalse();
        mockMvc.perform(get(ME).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.availablePoints").value(500))
                .andExpect(jsonPath("$.nextExpiringPoints").value(500));
        mockMvc.perform(get(HISTORY).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.content[0].type").value("REDEEM"))
                .andExpect(jsonPath("$.content[0].points").value(-2500))
                .andExpect(jsonPath("$.content[0].tierKey").value("GOLD"))
                .andExpect(jsonPath("$.content[0].orderUuid").value(order.getUuid().toString()));

        // Canceled: points back once, to the lots they came from, which keep their expiry date.
        reloaded.setStatus(OrderStatus.CANCELED);
        orderRepository.save(reloaded);
        assertThat(loyaltyService.restoreRedeemedPoints(reloaded)).isEqualTo(2_500);
        assertThat(loyaltyService.restoreRedeemedPoints(reloaded)).isZero();
        final LoyaltyTransactionEntity olderBack = loyaltyTransactionRepository.findById(older.getId()).orElseThrow();
        final LoyaltyTransactionEntity newerBack = loyaltyTransactionRepository.findById(newer.getId()).orElseThrow();
        assertThat(olderBack.getRemainingPoints()).isEqualTo(1_000);
        assertThat(olderBack.getExpiresAt()).isCloseTo(older.getExpiresAt(), within(1, ChronoUnit.MILLIS));
        assertThat(newerBack.getRemainingPoints()).isEqualTo(2_000);
        assertThat(newerBack.getExpiresAt()).isCloseTo(newer.getExpiresAt(), within(1, ChronoUnit.MILLIS));
        mockMvc.perform(get(ME).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.availablePoints").value(3000))
                .andExpect(jsonPath("$.nextExpiringPoints").value(1000));
        mockMvc.perform(get(HISTORY).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.content[0].type").value("REDEEM_CANCELED"))
                .andExpect(jsonPath("$.content[0].points").value(2500))
                .andExpect(jsonPath("$.content[0].remainingPoints").doesNotExist());

        // Deleting the order: its movements stay in the history, unlinked (no FK failure).
        loyaltyService.releaseOrder(reloaded);
        orderRepository.delete(orderRepository.findByUuid(order.getUuid()).orElseThrow());
        assertThat(orderRepository.findByUuid(order.getUuid())).isEmpty();
        assertThat(loyaltyTransactionRepository.findAll()).hasSize(4)
                .allSatisfy(movement -> assertThat(movement.getOrder()).isNull());
        assertThat(loyaltyAccountRepository.findByUser_Id(user.getId()).orElseThrow().getBalance()).isEqualTo(3_000);
    }

    private LoyaltyTransactionEntity seedLot(final LoyaltyAccountEntity account, final int points, final LocalDateTime expiresAt) {
        return loyaltyTransactionRepository.save(LoyaltyTransactionEntity.builder().account(account).type(LoyaltyTransactionType.EARN)
                .points(points).remainingPoints(points).expiresAt(expiresAt).occurredAt(LocalDateTime.now().minusDays(1)).build());
    }

    private UUID seedOrder(final OrderStatus status, final String subtotal, final String discount, final LocalDateTime shippedAt) {
        final OrderEntity order = OrderEntityBuilder.aValidOrderBuilder()
                .userEntity(user)
                .status(status)
                .subtotalAmount(new BigDecimal(subtotal))
                .discountAmount(discount != null ? new BigDecimal(discount) : null)
                .shippingCost(new BigDecimal("15.00"))
                .shippedAt(shippedAt)
                .build();
        return orderRepository.save(order).getUuid();
    }

    private JobExecution run(final Step step) throws Exception {
        final Job job = new JobBuilder("LOYALTY_FLOW_IT", jobRepository).start(step).build();
        return jobLauncher.run(job, new JobParametersBuilder().addString("run", UUID.randomUUID().toString()).toJobParameters());
    }

    private static void assertStepCompleted(final JobExecution execution) {
        assertThat(execution.getStepExecutions())
                .singleElement()
                .satisfies(step -> assertThat(step.getStatus())
                        .as("step failures: %s", step.getFailureExceptions())
                        .isEqualTo(BatchStatus.COMPLETED));
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    }
}
