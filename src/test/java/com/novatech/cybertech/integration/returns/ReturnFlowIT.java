package com.novatech.cybertech.integration.returns;

import com.novatech.cybertech.repositories.StoreCreditTransactionRepository;
import com.novatech.cybertech.entities.StoreCreditTransactionEntity;
import com.novatech.cybertech.entities.enums.StoreCreditTransactionType;
import com.novatech.cybertech.entities.enums.RefundMethod;
import com.novatech.cybertech.entities.CreditNoteEntity;
import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.repositories.CreditNoteRepository;
import com.novatech.cybertech.repositories.InvoiceRepository;
import com.novatech.cybertech.TestcontainersConfiguration;
import com.novatech.cybertech.dto.data.DiscountContext;
import com.novatech.cybertech.dto.data.PaymentAttemptResult;
import com.novatech.cybertech.dto.request.returns.ReturnInspectionRequestDto;
import com.novatech.cybertech.dto.request.stripe.StripeWebhookEventDto;
import com.novatech.cybertech.dto.response.order.PriceCalculationResultDto;
import com.novatech.cybertech.entities.NotificationEntity;
import com.novatech.cybertech.entities.PaymentEntity;
import com.novatech.cybertech.entities.enums.NotificationType;
import com.novatech.cybertech.entities.enums.PaymentAttemptStatus;
import com.novatech.cybertech.entities.enums.PaymentType;
import com.novatech.cybertech.entities.enums.ReturnInspectionDecision;
import com.novatech.cybertech.entities.enums.TransactionType;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.entities.valueObjects.Money;
import com.novatech.cybertech.events.PaymentRefundedEvent;
import com.novatech.cybertech.exceptions.DiscountUsageLimitReachedException;
import com.novatech.cybertech.exceptions.PaymentProcessingException;
import com.novatech.cybertech.fixtures.dto.PaymentDtoFixtures;
import com.novatech.cybertech.integration.order.OrderFlowIT;
import com.novatech.cybertech.repositories.LoyaltyAccountRepository;
import com.novatech.cybertech.repositories.LoyaltyTransactionRepository;
import com.novatech.cybertech.repositories.NotificationRepository;
import com.novatech.cybertech.repositories.PaymentAttemptRepository;
import com.novatech.cybertech.services.core.DiscountCampaignService;
import com.novatech.cybertech.services.core.OrderPaymentConfirmationTransactionalDelegate;
import com.novatech.cybertech.services.core.PaymentAttemptProcessor;
import com.novatech.cybertech.utils.ReturnInspectionSimulationUtils;
import org.awaitility.Awaitility;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import com.novatech.cybertech.events.AdminAlertEvent;
import com.novatech.cybertech.entities.enums.AdminAlertType;
import com.novatech.cybertech.fixtures.support.stubs.StripeEventBuilder;
import com.novatech.cybertech.services.core.PaymentWebhookService;
import com.stripe.model.Event;
import com.stripe.net.Webhook;
import java.time.Duration;
import com.novatech.cybertech.dto.request.returns.ReturnItemRequestDto;
import com.novatech.cybertech.dto.request.returns.ReturnRejectionRequestDto;
import com.novatech.cybertech.dto.request.returns.ReturnRequestCreateDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.OrderItemEntity;
import com.novatech.cybertech.entities.ProductEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.ReturnReason;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.exceptions.ReturnQuantityExceededException;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.OrderItemEntityBuilder;
import com.novatech.cybertech.fixtures.builders.ProductEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.fixtures.support.TestDataCleaner;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.ProductRepository;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.repositories.UserRepository;
import com.novatech.cybertech.services.core.ReturnRequestService;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.novatech.cybertech.fixtures.support.JwtTestUtils.jwtAdmin;
import static com.novatech.cybertech.fixtures.support.JwtTestUtils.jwtUser;
import static com.novatech.cybertech.utils.TestUtils.asJsonString;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Product returns end to end on real MySQL, through the API and the real Spring Batch steps: an
 * order delivered by the delivery step, a withdrawal approved at once, quantity accounting across
 * returns (rejected ones excepted), the admin decisions, the window, the simulated transit and two
 * concurrent requests on the same order; then the settlement (session 2): simulated and admin
 * inspection, refund through the mocked Stripe processor, the {@code charge.refunded} confirmation,
 * restock, loyalty and discount, the refund retries. Same context as {@code OrderFlowIT} (its
 * mocked {@code PaymentAttemptProcessor}, so no extra context).
 */
@Testcontainers
@AutoConfigureMockMvc
@ActiveProfiles("test")
@RecordApplicationEvents
@Import({TestcontainersConfiguration.class, OrderFlowIT.TestPaymentConfig.class})
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("ReturnFlowIT — request, approve / reject, transit, quantities, inspection, refund")
class ReturnFlowIT {

    private static final String RETURNS = "/api/v1/services/returns";
    private static final String MY_RETURNS = RETURNS + "/mine";
    private static final String MY_RETURN = RETURNS + "/{uuid}";
    private static final String ADMIN_RETURNS = "/api/v1/services/admin/returns";
    private static final String APPROVE = ADMIN_RETURNS + "/{uuid}/approve";
    private static final String REJECT = ADMIN_RETURNS + "/{uuid}/reject";
    private static final String DELIVER_STEP = "DeliverShippedOrdersTasklet";
    private static final String RECEIVE_STEP = "ReceiveApprovedReturnsTasklet";
    private static final String ADMIN_KC = "kc-admin-returns";
    private static final String ERROR_CODE = "$.errorCode";
    private static final String STATUS = "$.status";
    private static final String TRACKING = "$.trackingNumber";
    private static final String DHL_TRACKING_PATTERN = "RET-DHL-[0-9A-F]{12}";
    private static final String INSPECT = ADMIN_RETURNS + "/{uuid}/inspect";
    private static final String MY_CREDIT_NOTES = "/api/v1/services/credit-notes/mine";
    private static final String MY_STORE_CREDIT = "/api/v1/services/store-credit/me";
    private static final String AUTO_INSPECT_STEP = "AutoInspectReturnsTasklet";
    private static final String RETRY_REFUNDS_STEP = "RetryReturnRefundsTasklet";
    private static final String DISCOUNT_KEY = "IT-RETURNS";
    private static final String STRIPE_PAYMENT_ID = "pi_it_returns";
    private static final String REFUND_FAILURES = ADMIN_RETURNS + "/refund-failures";
    private static final String RETRY_REFUND = ADMIN_RETURNS + "/{uuid}/retry-refund";
    private static final String REFUNDED_MANUALLY = ADMIN_RETURNS + "/{uuid}/refunded-manually";

    @Autowired private MockMvc mockMvc;
    @Autowired private JobRepository jobRepository;
    @Autowired private JobLauncher jobLauncher;
    @Autowired @Qualifier(DELIVER_STEP) private Step deliverStep;
    @Autowired @Qualifier(RECEIVE_STEP) private Step receiveStep;
    @Autowired private UserRepository userRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private ReturnRequestRepository returnRequestRepository;
    @Autowired private CreditNoteRepository creditNoteRepository;
    @Autowired private InvoiceRepository invoiceRepository;
    @Autowired private StoreCreditTransactionRepository storeCreditTransactionRepository;
    @Autowired private ReturnRequestService returnRequestService;
    @Autowired private TestDataCleaner testDataCleaner;
    @Autowired private TransactionTemplate transactionTemplate;
    @Autowired @Qualifier(AUTO_INSPECT_STEP) private Step autoInspectStep;
    @Autowired @Qualifier(RETRY_REFUNDS_STEP) private Step retryRefundsStep;
    @Autowired private PaymentAttemptProcessor stripeProcessor;
    @Autowired private PaymentAttemptRepository paymentAttemptRepository;
    @Autowired private LoyaltyAccountRepository loyaltyAccountRepository;
    @Autowired private LoyaltyTransactionRepository loyaltyTransactionRepository;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private OrderPaymentConfirmationTransactionalDelegate paymentConfirmationDelegate;
    @Autowired private DiscountCampaignService discountCampaignService;
    @Autowired private PaymentWebhookService paymentWebhookService;
    @Autowired private ApplicationEvents applicationEvents;

    private UserEntity user;
    private ProductEntity laptop;
    private ProductEntity mouse;

    @BeforeEach
    void seed() {
        testDataCleaner.wipe();
        user = userRepository.save(UserEntityBuilder.aValidUserBuilder()
                .email("returns+" + UUID.randomUUID() + "@example.com")
                .keycloakId("kc-returns-" + UUID.randomUUID())
                .build());
        laptop = productRepository.save(ProductEntityBuilder.aValidProductBuilder().name("Laptop " + UUID.randomUUID()).build());
        mouse = productRepository.save(ProductEntityBuilder.aValidProductBuilder().name("Mouse " + UUID.randomUUID()).build());
    }

    @Test
    @DisplayName("shipped order delivered by the batch -> WITHDRAWAL APPROVED at once with a DHL tracking; listed in /mine; another user gets 404")
    void withdrawalOfADeliveredOrderIsApprovedAtOnce() throws Exception {
        final OrderEntity order = seedOrder(OrderStatus.SHIPPED, null, 2, 1);
        assertStepCompleted(run(deliverStep));
        assertThat(orderRepository.findByUuid(order.getUuid()).orElseThrow().getStatus()).isEqualTo(OrderStatus.DELIVERED);

        final String body = requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL, item(order, 0, 1))
                .andExpect(status().isCreated())
                .andExpect(hasStatus(ReturnStatus.APPROVED))
                .andExpect(jsonPath("$.statusLabel").value(ReturnStatus.APPROVED.getLabel()))
                .andExpect(jsonPath("$.reasonLabel").value("Droit de rétractation"))
                .andExpect(jsonPath(TRACKING, matchesPattern(DHL_TRACKING_PATTERN)))
                .andExpect(jsonPath("$.carrier").value("DHL"))
                .andExpect(jsonPath("$.orderUuid").value(order.getUuid().toString()))
                .andExpect(jsonPath("$.approvedAt").isNotEmpty())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].orderItemUuid").value(line(order, 0).getUuid().toString()))
                .andExpect(jsonPath("$.items[0].productUuid").value(laptop.getUuid().toString()))
                .andExpect(jsonPath("$.items[0].productName").value(laptop.getName()))
                .andExpect(jsonPath("$.items[0].quantity").value(1))
                .andExpect(jsonPath("$.items[0].unitPrice").value(500.0))
                .andReturn().getResponse().getContentAsString();
        final String returnUuid = JsonPath.read(body, "$.uuid");

        mockMvc.perform(get(MY_RETURNS).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].uuid").value(returnUuid))
                .andExpect(jsonPath("$.content[0].items[0].quantity").value(1));
        mockMvc.perform(get(MY_RETURN, returnUuid).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(hasStatus(ReturnStatus.APPROVED));
        mockMvc.perform(get(MY_RETURN, returnUuid).with(jwtUser("kc-someone-else")).accept(APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath(ERROR_CODE).value("RETURN_REQUEST_NOT_FOUND"));
        mockMvc.perform(get(MY_RETURNS).with(jwtUser("kc-someone-else")).accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.content", hasSize(0)));
    }

    @Test
    @DisplayName("partial return, then over-return -> 409; a rejected return gives its units back")
    void quantitiesAreAccountedAcrossReturns() throws Exception {
        final OrderEntity order = seedOrder(OrderStatus.DELIVERED, LocalDateTime.now().minusDays(1), 2, 1);

        final String first = uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.DEFECTIVE, item(order, 0, 1))
                .andExpect(status().isCreated())
                .andExpect(hasStatus(ReturnStatus.REQUESTED))
                .andExpect(jsonPath(TRACKING).doesNotExist()));
        // 2 ordered, 1 already in a return: 2 more is too many.
        requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL, item(order, 0, 2))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("RETURN_QUANTITY_EXCEEDED"));
        requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL, item(order, 0, 1), item(order, 1, 1))
                .andExpect(status().isCreated());
        // Everything is now in a return.
        requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL, item(order, 0, 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("RETURN_QUANTITY_EXCEEDED"));

        // The first one is rejected: its unit can be returned again.
        mockMvc.perform(post(REJECT, first).with(jwtAdmin(ADMIN_KC)).with(csrf())
                        .contentType(APPLICATION_JSON).content(asJsonString(ReturnRejectionRequestDto.builder().reason("No defect found").build())))
                .andExpect(status().isOk())
                .andExpect(hasStatus(ReturnStatus.REJECTED));
        requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL, item(order, 0, 1))
                .andExpect(status().isCreated());
        assertThat(returnRequestRepository.count()).isEqualTo(3);
    }

    @Test
    @DisplayName("DEFECTIVE -> REQUESTED, listed by the admin, approved with a tracking; a second decision -> 409")
    void defectiveIsApprovedByAnAdmin() throws Exception {
        final OrderEntity order = seedOrder(OrderStatus.DELIVERED, LocalDateTime.now().minusDays(3), 1, 1);
        final String returnUuid = uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.DEFECTIVE, item(order, 1, 1))
                .andExpect(status().isCreated())
                .andExpect(hasStatus(ReturnStatus.REQUESTED)));

        mockMvc.perform(get(ADMIN_RETURNS).param("status", "REQUESTED").with(jwtAdmin(ADMIN_KC)).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].uuid").value(returnUuid));
        mockMvc.perform(get(ADMIN_RETURNS).param("status", "APPROVED").with(jwtAdmin(ADMIN_KC)).accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.content", hasSize(0)));
        mockMvc.perform(post(APPROVE, returnUuid).with(jwtUser(user.getKeycloakId())).with(csrf()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(APPROVE, returnUuid).with(jwtAdmin(ADMIN_KC)).with(csrf()).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(hasStatus(ReturnStatus.APPROVED))
                .andExpect(jsonPath(TRACKING, matchesPattern(DHL_TRACKING_PATTERN)));

        mockMvc.perform(post(APPROVE, returnUuid).with(jwtAdmin(ADMIN_KC)).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("INVALID_RETURN_STATUS_TRANSITION"));
        mockMvc.perform(post(REJECT, returnUuid).with(jwtAdmin(ADMIN_KC)).with(csrf())
                        .contentType(APPLICATION_JSON).content(asJsonString(ReturnRejectionRequestDto.builder().reason("late").build())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("INVALID_RETURN_STATUS_TRANSITION"));
    }

    @Test
    @DisplayName("WRONG_ITEM rejected with a reason (blank reason -> 400); it cannot be approved afterwards")
    void rejectPath() throws Exception {
        final OrderEntity order = seedOrder(OrderStatus.DELIVERED, LocalDateTime.now().minusDays(1), 1, 1);
        final String returnUuid = uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.WRONG_ITEM, item(order, 0, 1))
                .andExpect(status().isCreated()));

        mockMvc.perform(post(REJECT, returnUuid).with(jwtAdmin(ADMIN_KC)).with(csrf())
                        .contentType(APPLICATION_JSON).content(asJsonString(ReturnRejectionRequestDto.builder().reason(" ").build())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(ERROR_CODE).value("INVALID_REQUEST"));
        mockMvc.perform(post(REJECT, returnUuid).with(jwtAdmin(ADMIN_KC)).with(csrf())
                        .contentType(APPLICATION_JSON).content(asJsonString(ReturnRejectionRequestDto.builder().reason("Product matches the order").build())))
                .andExpect(status().isOk())
                .andExpect(hasStatus(ReturnStatus.REJECTED))
                .andExpect(jsonPath("$.rejectionReason").value("Product matches the order"))
                .andExpect(jsonPath("$.rejectedAt").isNotEmpty())
                .andExpect(jsonPath(TRACKING).doesNotExist());
        mockMvc.perform(post(APPROVE, returnUuid).with(jwtAdmin(ADMIN_KC)).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("INVALID_RETURN_STATUS_TRANSITION"));
        mockMvc.perform(get(MY_RETURN, returnUuid).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(hasStatus(ReturnStatus.REJECTED))
                .andExpect(jsonPath("$.rejectionReason").value("Product matches the order"));
    }

    @Test
    @DisplayName("refused: past the 14-day window, not delivered, another user's order, a line of another order")
    void requestsOutsideTheRules() throws Exception {
        final OrderEntity late = seedOrder(OrderStatus.DELIVERED, LocalDateTime.now().minusDays(14).minusMinutes(1), 1, 1);
        requestReturn(user.getKeycloakId(), late, ReturnReason.WITHDRAWAL, item(late, 0, 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("RETURN_WINDOW_EXPIRED"));

        final OrderEntity justInTime = seedOrder(OrderStatus.DELIVERED, LocalDateTime.now().minusDays(14).plusMinutes(5), 1, 1);
        requestReturn(user.getKeycloakId(), justInTime, ReturnReason.WITHDRAWAL, item(justInTime, 0, 1))
                .andExpect(status().isCreated());

        final OrderEntity shipped = seedOrder(OrderStatus.SHIPPED, null, 1, 1);
        requestReturn(user.getKeycloakId(), shipped, ReturnReason.WITHDRAWAL, item(shipped, 0, 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("ORDER_NOT_RETURNABLE"));

        final OrderEntity delivered = seedOrder(OrderStatus.DELIVERED, LocalDateTime.now().minusDays(1), 1, 1);
        requestReturn("kc-someone-else", delivered, ReturnReason.WITHDRAWAL, item(delivered, 0, 1))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath(ERROR_CODE).value("ORDER_DOESNT_BELONGS_TO_USER"));
        requestReturn(user.getKeycloakId(), delivered, ReturnReason.WITHDRAWAL, item(justInTime, 0, 1))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(ERROR_CODE).value("RETURN_ITEM_NOT_IN_ORDER"));

        assertThat(returnRequestRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("transit step: approved > 1 h ago -> RECEIVED, recently approved and requested ones untouched, order still DELIVERED")
    void transitStepReceivesApprovedReturns() throws Exception {
        final OrderEntity order = seedOrder(OrderStatus.DELIVERED, LocalDateTime.now().minusDays(2), 2, 1);
        final UUID old = UUID.fromString(uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL, item(order, 0, 1))));
        final UUID recent = UUID.fromString(uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL, item(order, 0, 1))));
        final UUID requested = UUID.fromString(uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.DEFECTIVE, item(order, 1, 1))));
        final ReturnRequestEntity approvedLongAgo = returnRequestRepository.findByUuid(old).orElseThrow();
        approvedLongAgo.setApprovedAt(LocalDateTime.now().minusHours(2));
        returnRequestRepository.save(approvedLongAgo);

        assertStepCompleted(run(receiveStep));
        assertStepCompleted(run(receiveStep));

        final ReturnRequestEntity received = returnRequestRepository.findByUuid(old).orElseThrow();
        assertThat(received.getStatus()).isEqualTo(ReturnStatus.RECEIVED);
        assertThat(received.getReceivedAt()).isNotNull();
        assertThat(returnRequestRepository.findByUuid(recent).orElseThrow().getStatus()).isEqualTo(ReturnStatus.APPROVED);
        assertThat(returnRequestRepository.findByUuid(requested).orElseThrow().getStatus()).isEqualTo(ReturnStatus.REQUESTED);
        assertThat(orderRepository.findByUuid(order.getUuid()).orElseThrow().getStatus()).isEqualTo(OrderStatus.DELIVERED);
        mockMvc.perform(get(MY_RETURN, old).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(hasStatus(ReturnStatus.RECEIVED))
                .andExpect(jsonPath("$.statusLabel").value(ReturnStatus.RECEIVED.getLabel()))
                .andExpect(jsonPath("$.receivedAt").isNotEmpty());
        // A received return still counts: its units cannot be returned again.
        requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL, item(order, 0, 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("RETURN_QUANTITY_EXCEEDED"));
    }

    @Test
    @DisplayName("two requests for the whole line at the same time: one return, the other RETURN_QUANTITY_EXCEEDED")
    void concurrentRequestsNeverOverReturn() throws Exception {
        final OrderEntity order = seedOrder(OrderStatus.DELIVERED, LocalDateTime.now().minusDays(1), 2, 1);
        final ReturnRequestCreateDto wholeLine = ReturnRequestCreateDto.builder().orderUuid(order.getUuid())
                .reason(ReturnReason.WITHDRAWAL).items(List.of(item(order, 0, 2))).build();
        final CountDownLatch start = new CountDownLatch(1);
        final Callable<Throwable> requestCall = () -> {
            start.await();
            try {
                returnRequestService.requestReturn(user.getKeycloakId(), wholeLine);
                return null;
            } catch (Exception e) {
                return e;
            }
        };
        final List<Throwable> outcomes;
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            final Future<Throwable> first = pool.submit(requestCall);
            final Future<Throwable> second = pool.submit(requestCall);
            start.countDown();
            outcomes = Arrays.asList(first.get(), second.get());
        }

        assertThat(outcomes).filteredOn(Objects::isNull).hasSize(1);
        assertThat(outcomes).filteredOn(Objects::nonNull).singleElement().isInstanceOf(ReturnQuantityExceededException.class);
        assertThat(returnRequestRepository.count()).isEqualTo(1);
    }

    // --- session 2: inspection, settlement, refund ---

    @Test
    @DisplayName("full circuit: withdrawal of everything -> transit -> auto-inspection -> Stripe refund -> charge.refunded -> REFUNDED, order RETURNED")
    void totalWithdrawalIsRefundedAndTheOrderReturned() throws Exception {
        final OrderEntity order = seedPaidDeliveredOrder(DISCOUNT_KEY, new BigDecimal("20.00"));
        assertThat(balance()).isEqualTo(1_000);
        final int laptopStock = stockOf(laptop);
        final int mouseStock = stockOf(mouse);
        assertThatThrownBy(() -> discountCampaignService.checkUsageLimit(user, discountUsedOnce()))
                .isInstanceOf(DiscountUsageLimitReachedException.class);
        stripeRefundsSucceed();

        final UUID returnUuid = UUID.fromString(uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL, "Changed my mind",
                item(order, 0, 2), item(order, 1, 1))));
        transitAndInspect(returnUuid);

        final ReturnRequestEntity accepted = returnRequestRepository.findByUuid(returnUuid).orElseThrow();
        assertThat(accepted.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
        assertThat(accepted.isTotalReturn()).isTrue();
        assertThat(accepted.getRefundAmount()).isEqualByComparingTo("1010.00");
        assertThat(accepted.getRefundShippingAmount()).isEqualByComparingTo("10.00");
        assertThat(accepted.getRefundRequestedAt()).isNotNull();
        verify(stripeProcessor).refund(eq(order.getUuid()), eq(new Money(new BigDecimal("1010.00"), CurrencyCode.EUR)),
                eq("return-" + returnUuid), eq(STRIPE_PAYMENT_ID));
        assertThat(stockOf(laptop)).isEqualTo(laptopStock + 2);
        assertThat(stockOf(mouse)).isEqualTo(mouseStock + 1);
        assertThat(balance()).isZero();
        assertThat(loyaltyTransactionRepository.existsByReturnRequest_Id(accepted.getId())).isTrue();
        // Credit note issued at the acceptance; the order shipped before invoices existed gets a late invoice first.
        final InvoiceEntity lateInvoice = invoiceRepository.findByOrder_Id(order.getId()).orElseThrow();
        assertThat(lateInvoice.isLateIssue()).isTrue();
        final CreditNoteEntity creditNote = creditNoteRepository.findByReturnRequest_Id(accepted.getId()).orElseThrow();
        assertThat(creditNote.getNumber()).isEqualTo("AV-%d-%06d".formatted(creditNote.getIssuedAt().getYear(), creditNote.getId()));
        assertThat(creditNote.getInvoiceNumber()).isEqualTo(lateInvoice.getNumber());
        assertThat(creditNote.getTotalInclTax()).isEqualByComparingTo("1010.00");
        assertThat(creditNote.getTotalExclTax().add(creditNote.getTotalVat())).isEqualByComparingTo("1010.00");
        assertThat(creditNote.getLines()).hasSize(3);
        assertThat(creditNote.getLines().stream().map(line -> line.totalInclTax()).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("1010.00");
        assertThat(accepted.getCreditNoteNumber()).isEqualTo(creditNote.getNumber());
        mockMvc.perform(get(MY_CREDIT_NOTES).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].number").value(creditNote.getNumber()))
                .andExpect(jsonPath("$.content[0].invoiceNumber").value(lateInvoice.getNumber()))
                .andExpect(jsonPath("$.content[0].returnUuid").value(returnUuid.toString()));

        confirmRefundWebhook(order);

        mockMvc.perform(get(MY_RETURN, returnUuid).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(hasStatus(ReturnStatus.REFUNDED))
                .andExpect(jsonPath("$.refundAmount").value(1010.0))
                .andExpect(jsonPath("$.refundShippingAmount").value(10.0))
                .andExpect(jsonPath("$.totalReturn").value(true))
                .andExpect(jsonPath("$.vatBreakdown[0].amountInclTax").isNotEmpty())
                .andExpect(jsonPath("$.items[*].restocked").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(true))))
                .andExpect(jsonPath("$.inspectedAt").isNotEmpty())
                .andExpect(jsonPath("$.acceptedAt").isNotEmpty())
                .andExpect(jsonPath("$.refundedAt").isNotEmpty())
                .andExpect(jsonPath("$.creditNoteNumber").value(creditNote.getNumber()))
                .andExpect(jsonPath("$.creditNoteUuid").value(creditNote.getUuid().toString()));
        final OrderEntity returned = orderRepository.findByUuid(order.getUuid()).orElseThrow();
        assertThat(returned.getStatus()).isEqualTo(OrderStatus.RETURNED);
        assertThat(returned.getReturnedAmount()).isEqualByComparingTo("1010.00");
        // The order no longer counts as a use of the discount.
        discountCampaignService.checkUsageLimit(user, discountUsedOnce());
        awaitNotifications(NotificationType.RETURN_APPROVED, NotificationType.RETURN_RECEIVED, NotificationType.RETURN_REFUNDED);
    }

    @Test
    @DisplayName("partial DEFECTIVE return inspected by an admin: refunded, not restocked, order stays DELIVERED")
    void partialDefectiveReturnKeepsTheOrderDelivered() throws Exception {
        final OrderEntity order = seedPaidDeliveredOrder(null, BigDecimal.ZERO);
        final int laptopStock = stockOf(laptop);
        stripeRefundsSucceed();
        final UUID returnUuid = UUID.fromString(uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.DEFECTIVE, "Dead pixel",
                item(order, 0, 1))));
        mockMvc.perform(post(APPROVE, returnUuid).with(jwtAdmin(ADMIN_KC)).with(csrf()).accept(APPLICATION_JSON))
                .andExpect(status().isOk());
        backdate(returnUuid, 2);
        assertStepCompleted(run(receiveStep));

        mockMvc.perform(post(INSPECT, returnUuid).with(jwtAdmin(ADMIN_KC)).with(csrf())
                        .contentType(APPLICATION_JSON).accept(APPLICATION_JSON)
                        .content(asJsonString(ReturnInspectionRequestDto.builder().decision(ReturnInspectionDecision.ACCEPT).build())))
                .andExpect(status().isOk())
                .andExpect(hasStatus(ReturnStatus.ACCEPTED))
                .andExpect(jsonPath("$.refundAmount").value(500.0))
                .andExpect(jsonPath("$.totalReturn").value(false))
                .andExpect(jsonPath("$.items[0].restocked").value(false))
                .andExpect(jsonPath("$.creditNoteNumber").isNotEmpty());
        // Partial return: one line (the laptop), no shipping line.
        final CreditNoteEntity creditNote = creditNoteRepository.findByReturnRequest_Id(
                returnRequestRepository.findByUuid(returnUuid).orElseThrow().getId()).orElseThrow();
        assertThat(creditNote.getLines()).singleElement().satisfies(line -> {
            assertThat(line.quantity()).isEqualTo(1);
            assertThat(line.totalInclTax()).isEqualByComparingTo("500.00");
        });
        assertThat(creditNote.getTotalInclTax()).isEqualByComparingTo("500.00");
        // Inspecting twice is refused.
        mockMvc.perform(post(INSPECT, returnUuid).with(jwtAdmin(ADMIN_KC)).with(csrf())
                        .contentType(APPLICATION_JSON).accept(APPLICATION_JSON)
                        .content(asJsonString(ReturnInspectionRequestDto.builder().decision(ReturnInspectionDecision.ACCEPT).build())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("INVALID_RETURN_STATUS_TRANSITION"));

        confirmRefundWebhook(order);

        assertThat(returnRequestRepository.findByUuid(returnUuid).orElseThrow().getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        final OrderEntity stillDelivered = orderRepository.findByUuid(order.getUuid()).orElseThrow();
        assertThat(stillDelivered.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(stillDelivered.getReturnedAmount()).isEqualByComparingTo("500.00");
        assertThat(stockOf(laptop)).isEqualTo(laptopStock);
        assertThat(balance()).isEqualTo(1_020 - 500);
        // The rest of the order can still be returned.
        requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL, item(order, 0, 1)).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("store credit: credited and REFUNDED at the acceptance without Stripe; the rest, by card, takes only what is left paid")
    void storeCreditReturnIsCreditedAtOnce() throws Exception {
        final OrderEntity order = seedPaidDeliveredOrder(null, BigDecimal.ZERO);
        stripeRefundsSucceed();
        final ReturnRequestCreateDto storeCreditRequest = ReturnRequestCreateDto.builder().orderUuid(order.getUuid())
                .reason(ReturnReason.WITHDRAWAL).items(List.of(item(order, 0, 1))).refundMethod(RefundMethod.STORE_CREDIT).build();
        final UUID returnUuid = UUID.fromString(uuidOf(mockMvc.perform(post(RETURNS).with(jwtUser(user.getKeycloakId())).with(csrf())
                .contentType(APPLICATION_JSON).accept(APPLICATION_JSON).content(asJsonString(storeCreditRequest)))
                .andExpect(jsonPath("$.refundMethod").value("STORE_CREDIT"))));

        transitAndInspect(returnUuid);

        final ReturnRequestEntity refunded = returnRequestRepository.findByUuid(returnUuid).orElseThrow();
        assertThat(refunded.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        assertThat(refunded.getRefundAmount()).isEqualByComparingTo("500.00");
        assertThat(refunded.getRefundedAt()).isNotNull();
        assertThat(refunded.getRefundRequestedAt()).isNull();
        assertThat(refunded.getCreditNoteNumber()).startsWith("AV-");
        verify(stripeProcessor, never()).refund(any(), any(), eq("return-" + returnUuid), any());
        final OrderEntity stillDelivered = orderRepository.findByUuid(order.getUuid()).orElseThrow();
        assertThat(stillDelivered.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(stillDelivered.getReturnedAmount()).isEqualByComparingTo("500.00");
        assertThat(storeCreditTransactionRepository.findByReturnRequest_Id(refunded.getId())).hasValueSatisfying(lot ->
                assertThat(lot.getExpiresAt()).isAfter(LocalDateTime.now().plusDays(364)));
        mockMvc.perform(get(MY_STORE_CREDIT).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(500.0))
                .andExpect(jsonPath("$.nextExpiringAmount").value(500.0));
        mockMvc.perform(get(MY_STORE_CREDIT + "/history").with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].type").value("CREDIT"))
                .andExpect(jsonPath("$.content[0].returnUuid").value(returnUuid.toString()));
        awaitNotifications(NotificationType.RETURN_REFUNDED);

        // The rest by card: 1030 paid, 500 already given as store credit, so 530 go back to the card.
        final UUID cardReturnUuid = UUID.fromString(uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL,
                item(order, 0, 1), item(order, 1, 1))));
        transitAndInspect(cardReturnUuid);

        final ReturnRequestEntity accepted = returnRequestRepository.findByUuid(cardReturnUuid).orElseThrow();
        assertThat(accepted.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
        assertThat(accepted.isTotalReturn()).isTrue();
        assertThat(accepted.getRefundAmount()).isEqualByComparingTo("530.00");
        verify(stripeProcessor).refund(eq(order.getUuid()), eq(new Money(new BigDecimal("530.00"), CurrencyCode.EUR)),
                eq("return-" + cardReturnUuid), eq(STRIPE_PAYMENT_ID));
        confirmRefundWebhook(order);
        final OrderEntity returned = orderRepository.findByUuid(order.getUuid()).orElseThrow();
        assertThat(returned.getStatus()).isEqualTo(OrderStatus.RETURNED);
        assertThat(returned.getReturnedAmount()).isEqualByComparingTo("1030.00");
    }

    @Test
    @DisplayName("lot C2b: order paid 730 by card + 300 by store credit, total return -> 730 on the card, 300 back to the store credit")
    void totalReturnOfAnOrderPaidInPartByStoreCreditSplitsTheRefund() throws Exception {
        final OrderEntity order = seedPaidDeliveredOrderWithStoreCredit(new BigDecimal("300.00"));
        stripeRefundsSucceed();
        final UUID returnUuid = UUID.fromString(uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL,
                item(order, 0, 2), item(order, 1, 1))));

        transitAndInspect(returnUuid);

        final ReturnRequestEntity accepted = returnRequestRepository.findByUuid(returnUuid).orElseThrow();
        assertThat(accepted.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
        assertThat(accepted.getRefundAmount()).isEqualByComparingTo("1030.00");
        assertThat(accepted.getStoreCreditRestoredAmount()).isEqualByComparingTo("300.00");
        verify(stripeProcessor).refund(eq(order.getUuid()), eq(new Money(new BigDecimal("730.00"), CurrencyCode.EUR)),
                eq("return-" + returnUuid), eq(STRIPE_PAYMENT_ID));
        // The store credit part is back at once, on the lot the order used.
        mockMvc.perform(get(MY_STORE_CREDIT).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.balance").value(300.0));
        mockMvc.perform(get(MY_STORE_CREDIT + "/history").with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.content[*].type").value(org.hamcrest.Matchers.hasItem("RESTORE")));

        confirmRefundWebhook(order);

        mockMvc.perform(get(MY_RETURN, returnUuid).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(hasStatus(ReturnStatus.REFUNDED))
                .andExpect(jsonPath("$.storeCreditRestoredAmount").value(300.0));
        final OrderEntity returned = orderRepository.findByUuid(order.getUuid()).orElseThrow();
        assertThat(returned.getStatus()).isEqualTo(OrderStatus.RETURNED);
        assertThat(returned.getReturnedAmount()).isEqualByComparingTo("1030.00");
        assertThat(returned.getStoreCreditAmount()).isEqualByComparingTo("0");
        awaitNotifications(NotificationType.RETURN_REFUNDED);
    }

    @Test
    @DisplayName("lot C2b: order paid by store credit only, partial return -> back to the store credit, REFUNDED at once without Stripe")
    void returnOfAnOrderPaidByStoreCreditOnlyIsRefundedAtOnce() throws Exception {
        final OrderEntity order = seedPaidDeliveredOrderWithStoreCredit(new BigDecimal("1030.00"));
        final UUID returnUuid = UUID.fromString(uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL,
                item(order, 0, 1))));

        transitAndInspect(returnUuid);

        final ReturnRequestEntity refunded = returnRequestRepository.findByUuid(returnUuid).orElseThrow();
        assertThat(refunded.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        assertThat(refunded.getRefundAmount()).isEqualByComparingTo("500.00");
        assertThat(refunded.getStoreCreditRestoredAmount()).isEqualByComparingTo("500.00");
        assertThat(refunded.getRefundRequestedAt()).isNull();
        verify(stripeProcessor, never()).refund(any(), any(), any(), any());
        mockMvc.perform(get(MY_STORE_CREDIT).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.balance").value(500.0));
        final OrderEntity stillDelivered = orderRepository.findByUuid(order.getUuid()).orElseThrow();
        assertThat(stillDelivered.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(stillDelivered.getReturnedAmount()).isEqualByComparingTo("500.00");
        assertThat(stillDelivered.getStoreCreditAmount()).isEqualByComparingTo("530.00");
        awaitNotifications(NotificationType.RETURN_REFUNDED);
    }

    @Test
    @DisplayName("#REFUSE in the comment: the simulated inspection refuses it, nothing refunded nor restocked")
    void refuseMarkerIsRefusedWithoutRefund() throws Exception {
        final OrderEntity order = seedPaidDeliveredOrder(null, BigDecimal.ZERO);
        final int laptopStock = stockOf(laptop);
        final UUID returnUuid = UUID.fromString(uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL,
                "#refuse used and scratched", item(order, 0, 1))));

        transitAndInspect(returnUuid);

        mockMvc.perform(get(MY_RETURN, returnUuid).with(jwtUser(user.getKeycloakId())).accept(APPLICATION_JSON))
                .andExpect(hasStatus(ReturnStatus.REFUSED_AFTER_INSPECTION))
                .andExpect(jsonPath("$.refusalReason").value(ReturnInspectionSimulationUtils.SIMULATED_REFUSAL_REASON))
                .andExpect(jsonPath("$.refundAmount").doesNotExist())
                .andExpect(jsonPath("$.items[0].restocked").value(false));
        verify(stripeProcessor, never()).refund(any(), any(), any(), any());
        assertThat(stockOf(laptop)).isEqualTo(laptopStock);
        assertThat(balance()).isEqualTo(1_020);
        assertThat(orderRepository.findByUuid(order.getUuid()).orElseThrow().getStatus()).isEqualTo(OrderStatus.DELIVERED);
        awaitNotifications(NotificationType.RETURN_REFUSED);
    }

    @Test
    @DisplayName("Stripe down at acceptance: the failure is counted, the retry step refunds under the same key")
    void failedRefundIsRetriedWithTheSameKey() throws Exception {
        final OrderEntity order = seedPaidDeliveredOrder(null, BigDecimal.ZERO);
        when(stripeProcessor.refund(any(), any(), any(), any()))
                .thenThrow(new PaymentProcessingException("Stripe unavailable"))
                .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "re_retried"));
        final UUID returnUuid = UUID.fromString(uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL, "Too big",
                item(order, 1, 1))));

        transitAndInspect(returnUuid);

        final ReturnRequestEntity failed = returnRequestRepository.findByUuid(returnUuid).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
        assertThat(failed.getRefundRequestedAt()).isNull();
        assertThat(failed.getRefundAttempts()).isEqualTo(1);
        assertThat(failed.getRefundLastError()).contains("Stripe unavailable");

        transactionTemplate.executeWithoutResult(tx -> {
            final ReturnRequestEntity entity = returnRequestRepository.findByUuid(returnUuid).orElseThrow();
            entity.setAcceptedAt(LocalDateTime.now().minusMinutes(10));
            returnRequestRepository.save(entity);
        });
        assertStepCompleted(run(retryRefundsStep));

        final ReturnRequestEntity retried = returnRequestRepository.findByUuid(returnUuid).orElseThrow();
        assertThat(retried.getRefundRequestedAt()).isNotNull();
        assertThat(retried.getRefundLastError()).isNull();
        verify(stripeProcessor, times(2)).refund(eq(order.getUuid()), eq(new Money(new BigDecimal("20.00"), CurrencyCode.EUR)),
                eq("return-" + returnUuid), eq(STRIPE_PAYMENT_ID));

        confirmRefundWebhook(order);
        assertThat(returnRequestRepository.findByUuid(returnUuid).orElseThrow().getStatus()).isEqualTo(ReturnStatus.REFUNDED);
    }

    @Test
    @DisplayName("returns 3/3: refund abandoned after the max attempts -> listed for the admin -> retried by hand, then settled by hand")
    void abandonedRefundIsFollowedUpByAnAdmin() throws Exception {
        final OrderEntity order = seedPaidDeliveredOrder(null, BigDecimal.ZERO);
        when(stripeProcessor.refund(any(), any(), any(), any())).thenThrow(new PaymentProcessingException("Stripe unavailable"));
        final UUID returnUuid = UUID.fromString(uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL, item(order, 0, 1))));
        transitAndInspect(returnUuid);
        // The retry job gave up (attempts at the maximum).
        transactionTemplate.executeWithoutResult(tx -> {
            final ReturnRequestEntity entity = returnRequestRepository.findByUuid(returnUuid).orElseThrow();
            entity.setRefundAttempts(5);
            returnRequestRepository.save(entity);
        });

        mockMvc.perform(get(REFUND_FAILURES).with(jwtAdmin(ADMIN_KC)).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].returnUuid").value(returnUuid.toString()))
                .andExpect(jsonPath("$.content[0].customerEmail").value(user.getEmail()))
                .andExpect(jsonPath("$.content[0].outstandingCardRefund").value(500.0))
                .andExpect(jsonPath("$.content[0].abandoned").value(true))
                .andExpect(jsonPath("$.content[0].refundLastError", org.hamcrest.Matchers.containsString("Stripe unavailable")));

        // Retry by hand: Stripe still down, the failure is counted again on a fresh series.
        mockMvc.perform(post(RETRY_REFUND, returnUuid).with(jwtAdmin(ADMIN_KC)).with(csrf()).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(hasStatus(ReturnStatus.ACCEPTED));
        assertThat(returnRequestRepository.findByUuid(returnUuid).orElseThrow().getRefundAttempts()).isEqualTo(1);

        // Settled outside Stripe: REFUNDED, refund e-mail, gone from the list.
        mockMvc.perform(post(REFUNDED_MANUALLY, returnUuid).with(jwtAdmin(ADMIN_KC)).with(csrf())
                        .contentType(APPLICATION_JSON).accept(APPLICATION_JSON).content("{\"note\":\"Virement VIR-2026-001\"}"))
                .andExpect(status().isOk())
                .andExpect(hasStatus(ReturnStatus.REFUNDED))
                .andExpect(jsonPath("$.refundedManually").value(true));
        final ReturnRequestEntity refunded = returnRequestRepository.findByUuid(returnUuid).orElseThrow();
        assertThat(refunded.getManualRefundNote()).isEqualTo("Virement VIR-2026-001");
        assertThat(orderRepository.findByUuid(order.getUuid()).orElseThrow().getReturnedAmount()).isEqualByComparingTo("500.00");
        mockMvc.perform(get(REFUND_FAILURES).with(jwtAdmin(ADMIN_KC)).accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.content", hasSize(0)));
        mockMvc.perform(post(REFUNDED_MANUALLY, returnUuid).with(jwtAdmin(ADMIN_KC)).with(csrf())
                        .contentType(APPLICATION_JSON).accept(APPLICATION_JSON).content("{\"note\":\"again\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("INVALID_RETURN_STATUS_TRANSITION"));
        awaitNotifications(NotificationType.RETURN_REFUNDED);
    }

    @Test
    @DisplayName("refund.failed: refund REFUNDED then refused by the bank -> return ACCEPTED again, customer and admins told, listed; admin retry under a new key")
    void refundFailedAtTheBankReopensTheReturn() throws Exception {
        final OrderEntity order = seedPaidDeliveredOrder(null, BigDecimal.ZERO);
        when(stripeProcessor.refund(any(), any(), any(), any())).thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "re_it_bank_refused"));
        final UUID returnUuid = UUID.fromString(uuidOf(requestReturn(user.getKeycloakId(), order, ReturnReason.WITHDRAWAL, item(order, 0, 1))));
        transitAndInspect(returnUuid);
        confirmRefundWebhook(order);
        assertThat(returnRequestRepository.findByUuid(returnUuid).orElseThrow().getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        assertThat(orderRepository.findByUuid(order.getUuid()).orElseThrow().getReturnedAmount()).isEqualByComparingTo("500.00");

        refundFailedWebhook("re_it_bank_refused");

        final ReturnRequestEntity reopened = returnRequestRepository.findByUuid(returnUuid).orElseThrow();
        assertThat(reopened.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
        assertThat(reopened.getRefundRequestedAt()).isNull();
        assertThat(reopened.getRefundedAt()).isNull();
        assertThat(reopened.getRefundGeneration()).isEqualTo(1);
        assertThat(orderRepository.findByUuid(order.getUuid()).orElseThrow().getReturnedAmount()).isEqualByComparingTo("0");
        assertThat(paymentAttemptRepository.findByStripePaymentID("re_it_bank_refused").orElseThrow().getStatus())
                .isEqualTo(PaymentAttemptStatus.FAILED);
        assertThat(applicationEvents.stream(AdminAlertEvent.class).map(event -> event.getAdminAlertDto().getType()))
                .containsExactly(AdminAlertType.RETURN_REFUND_FAILED);
        mockMvc.perform(get(REFUND_FAILURES).with(jwtAdmin(ADMIN_KC)).accept(APPLICATION_JSON))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].returnUuid").value(returnUuid.toString()))
                .andExpect(jsonPath("$.content[0].outstandingCardRefund").value(500.0))
                .andExpect(jsonPath("$.content[0].abandoned").value(true))
                .andExpect(jsonPath("$.content[0].refundLastError", org.hamcrest.Matchers.containsString("expired_or_canceled_card")));
        // Delivered twice by Stripe: changes nothing more.
        refundFailedWebhook("re_it_bank_refused");
        assertThat(applicationEvents.stream(AdminAlertEvent.class)).hasSize(1);
        // The retry job leaves it alone (attempts at the maximum).
        reset(stripeProcessor);
        assertStepCompleted(run(retryRefundsStep));
        verify(stripeProcessor, never()).refund(any(), any(), any(), any());

        // The customer has a new card: admin retry, a new key so Stripe creates a new refund.
        when(stripeProcessor.refund(any(), any(), any(), any())).thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "re_it_second"));
        mockMvc.perform(post(RETRY_REFUND, returnUuid).with(jwtAdmin(ADMIN_KC)).with(csrf()).accept(APPLICATION_JSON))
                .andExpect(status().isOk());
        verify(stripeProcessor).refund(eq(order.getUuid()), eq(new Money(new BigDecimal("500.00"), CurrencyCode.EUR)),
                eq("return-" + returnUuid + "-r1"), eq(STRIPE_PAYMENT_ID));
        confirmRefundWebhook(order);
        assertThat(returnRequestRepository.findByUuid(returnUuid).orElseThrow().getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        assertThat(orderRepository.findByUuid(order.getUuid()).orElseThrow().getReturnedAmount()).isEqualByComparingTo("500.00");
        awaitNotifications(NotificationType.RETURN_REFUND_FAILED);
    }

    /** What Stripe sends when the bank refuses a refund it had accepted: {@code refund.failed}, through the webhook service. */
    private void refundFailedWebhook(final String refundId) throws Exception {
        final String secret = "whsec_it_refund_failed";
        final String payload = """
                {"id": "evt_%s", "object": "event", "api_version": "2024-04-10", "created": %d, "type": "refund.failed",
                 "livemode": false, "pending_webhooks": 0, "request": {"id": null, "idempotency_key": null},
                 "data": {"object": {"id": "%s", "object": "refund", "amount": 50000, "currency": "eur",
                   "payment_intent": "%s", "status": "failed", "failure_reason": "expired_or_canceled_card"}}}
                """.formatted(UUID.randomUUID().toString().replace("-", ""), System.currentTimeMillis() / 1000L, refundId, STRIPE_PAYMENT_ID);
        final StripeEventBuilder.Signed signed = StripeEventBuilder.signedPayloadNow(secret, payload);
        final Event event = Webhook.constructEvent(signed.payload(), signed.header(), secret);
        paymentWebhookService.handleEvent(event, signed.payload());
    }

    private void stripeRefundsSucceed() {
        when(stripeProcessor.refund(any(), any(), any(), any()))
                .thenReturn(new PaymentAttemptResult(PaymentAttemptStatus.SUCCESS, "re_" + UUID.randomUUID()));
    }

    /** Transit done (approved 2 h ago), then received 20 min ago: the simulated inspection picks it. */
    private void transitAndInspect(final UUID returnUuid) throws Exception {
        backdate(returnUuid, 2);
        assertStepCompleted(run(receiveStep));
        transactionTemplate.executeWithoutResult(tx -> {
            final ReturnRequestEntity entity = returnRequestRepository.findByUuid(returnUuid).orElseThrow();
            entity.setReceivedAt(LocalDateTime.now().minusMinutes(20));
            returnRequestRepository.save(entity);
        });
        assertStepCompleted(run(autoInspectStep));
    }

    private void backdate(final UUID returnUuid, final int hours) {
        transactionTemplate.executeWithoutResult(tx -> {
            final ReturnRequestEntity entity = returnRequestRepository.findByUuid(returnUuid).orElseThrow();
            entity.setApprovedAt(LocalDateTime.now().minusHours(hours));
            returnRequestRepository.save(entity);
        });
    }

    /** What Stripe sends once the refund is done: {@code charge.refunded} for the order, through the outbox delegate. */
    private void confirmRefundWebhook(final OrderEntity order) {
        final StripeWebhookEventDto event = PaymentDtoFixtures.aValidPaymentSucceededEvent();
        event.getData().getPaymentIntentPayload().getMetadata().put("order_uuid", order.getUuid().toString());
        paymentConfirmationDelegate.handleRefundWithinTransaction(new PaymentRefundedEvent(event));
    }

    private void awaitNotifications(final NotificationType... types) {
        Awaitility.await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(notificationRepository.findAll()).extracting(NotificationEntity::getNotificationType).contains(types));
    }

    private PriceCalculationResultDto discountUsedOnce() {
        return PriceCalculationResultDto.builder().discountAmount(BigDecimal.TEN)
                .appliedDiscount(DiscountContext.builder().discountKey(DISCOUNT_KEY).maxUsesPerUser(1).build()).build();
    }

    private int stockOf(final ProductEntity product) {
        return productRepository.findById(product.getId()).orElseThrow().getStock();
    }

    private int balance() {
        return loyaltyAccountRepository.findByUser_Id(user.getId()).map(account -> account.getBalance()).orElse(0);
    }

    /**
     * {@link #seedOrder} shipped with 2 laptops and 1 mouse (1020), shipping 10, paid by card in
     * full, then delivered by the batch step (which credits the loyalty points).
     */
    private OrderEntity seedPaidDeliveredOrder(final String discountKey, final BigDecimal discount) throws Exception {
        final OrderEntity seeded = seedOrder(OrderStatus.SHIPPED, null, 2, 1);
        final BigDecimal total = new BigDecimal("1030.00").subtract(discount);
        transactionTemplate.executeWithoutResult(tx -> {
            final OrderEntity order = orderRepository.findByUuid(seeded.getUuid()).orElseThrow();
            order.setSubtotalAmount(new BigDecimal("1020.00"));
            order.setDiscountAmount(discount);
            if (discountKey != null) {
                order.setDiscountKey(discountKey);
            }
            order.setShippingCost(new BigDecimal("10.00"));
            order.setTotalAmount(new Money(total, CurrencyCode.EUR));
            order.getOrderItemEntities().forEach(line -> line.setVatRate(new BigDecimal("20.00")));
            orderRepository.save(order);
            paymentAttemptRepository.save(PaymentEntity.builder()
                    .orderEntity(order)
                    .amount(new Money(total, CurrencyCode.EUR))
                    .paymentType(PaymentType.VISA)
                    .transactionType(TransactionType.PAYMENT)
                    .status(PaymentAttemptStatus.SUCCESS)
                    .idempotencyKey("it-pay-" + UUID.randomUUID())
                    .stripePaymentID(STRIPE_PAYMENT_ID)
                    .build());
        });
        assertStepCompleted(run(deliverStep));
        reset(stripeProcessor);
        return seeded;
    }

    /**
     * {@link #seedPaidDeliveredOrder} without discount, {@code storeCredit} of its 1030 paid by store
     * credit (a spent lot and its USE row, as at checkout), the rest by card (no card payment when 0).
     */
    private OrderEntity seedPaidDeliveredOrderWithStoreCredit(final BigDecimal storeCredit) throws Exception {
        final OrderEntity seeded = seedPaidDeliveredOrder(null, BigDecimal.ZERO);
        final BigDecimal card = new BigDecimal("1030.00").subtract(storeCredit);
        transactionTemplate.executeWithoutResult(tx -> {
            final OrderEntity order = orderRepository.findByUuid(seeded.getUuid()).orElseThrow();
            order.setStoreCreditAmount(storeCredit);
            orderRepository.save(order);
            paymentAttemptRepository.findAll().stream()
                    .filter(payment -> payment.getOrderEntity() != null && payment.getOrderEntity().getId().equals(order.getId()))
                    .forEach(payment -> {
                        if (card.signum() == 0) {
                            paymentAttemptRepository.delete(payment);
                        } else {
                            payment.setAmount(new Money(card, CurrencyCode.EUR));
                            paymentAttemptRepository.save(payment);
                        }
                    });
            final UserEntity owner = userRepository.findById(user.getId()).orElseThrow();
            final StoreCreditTransactionEntity lot = storeCreditTransactionRepository.save(StoreCreditTransactionEntity.builder()
                    .user(owner).type(StoreCreditTransactionType.CREDIT).amount(storeCredit).remainingAmount(BigDecimal.ZERO)
                    .expiresAt(LocalDateTime.now().plusMonths(6)).occurredAt(LocalDateTime.now().minusDays(10)).build());
            storeCreditTransactionRepository.save(StoreCreditTransactionEntity.builder()
                    .user(owner).type(StoreCreditTransactionType.USE).amount(storeCredit.negate()).order(order).lotId(lot.getId())
                    .occurredAt(LocalDateTime.now().minusDays(5)).build());
        });
        return seeded;
    }

    private ResultActions requestReturn(final String keycloakId, final OrderEntity order, final ReturnReason reason, final String comment,
                                        final ReturnItemRequestDto... items) throws Exception {
        final ReturnRequestCreateDto request = ReturnRequestCreateDto.builder()
                .orderUuid(order.getUuid()).reason(reason).items(List.of(items)).comment(comment).build();
        return mockMvc.perform(post(RETURNS).with(jwtUser(keycloakId)).with(csrf())
                .contentType(APPLICATION_JSON).accept(APPLICATION_JSON).content(asJsonString(request)));
    }

    // --- helpers ---

    private ResultActions requestReturn(final String keycloakId, final OrderEntity order, final ReturnReason reason,
                                        final ReturnItemRequestDto... items) throws Exception {
        final ReturnRequestCreateDto request = ReturnRequestCreateDto.builder()
                .orderUuid(order.getUuid()).reason(reason).items(List.of(items)).comment("IT").build();
        return mockMvc.perform(post(RETURNS).with(jwtUser(keycloakId)).with(csrf())
                .contentType(APPLICATION_JSON).accept(APPLICATION_JSON).content(asJsonString(request)));
    }

    private static String uuidOf(final ResultActions result) throws Exception {
        return JsonPath.read(result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.uuid");
    }

    private static org.springframework.test.web.servlet.ResultMatcher hasStatus(final ReturnStatus status) {
        return jsonPath(STATUS).value(status.name());
    }

    private static ReturnItemRequestDto item(final OrderEntity order, final int line, final int quantity) {
        return ReturnItemRequestDto.builder().orderItemUuid(line(order, line).getUuid()).quantity(quantity).build();
    }

    private static OrderItemEntity line(final OrderEntity order, final int index) {
        return order.getOrderItemEntities().get(index);
    }

    /**
     * Order of {@link #user}: line 0 = laptopQuantity x laptop at 500, line 1 = mouseQuantity x mouse
     * at 20. A {@code SHIPPED} order was handed to the carrier 2 hours ago (past the delivery delay).
     */
    private OrderEntity seedOrder(final OrderStatus status, final LocalDateTime deliveredAt, final int laptopQuantity, final int mouseQuantity) {
        return transactionTemplate.execute(tx -> {
            final OrderEntity order = OrderEntityBuilder.aValidOrderBuilder()
                    .userEntity(userRepository.findById(user.getId()).orElseThrow())
                    .status(status)
                    .shippedAt(status == OrderStatus.SHIPPED ? LocalDateTime.now().minusHours(2) : null)
                    .deliveredAt(deliveredAt)
                    .orderItemEntities(new ArrayList<>())
                    .build();
            order.getOrderItemEntities().add(OrderItemEntityBuilder.aValidOrderItemBuilder().orderEntity(order)
                    .productEntity(productRepository.findById(laptop.getId()).orElseThrow())
                    .quantity(laptopQuantity).unitPrice(new BigDecimal("500.00"))
                    .subtotal(new BigDecimal("500.00").multiply(BigDecimal.valueOf(laptopQuantity))).build());
            order.getOrderItemEntities().add(OrderItemEntityBuilder.aValidOrderItemBuilder().orderEntity(order)
                    .productEntity(productRepository.findById(mouse.getId()).orElseThrow())
                    .quantity(mouseQuantity).unitPrice(new BigDecimal("20.00"))
                    .subtotal(new BigDecimal("20.00").multiply(BigDecimal.valueOf(mouseQuantity))).build());
            return orderRepository.save(order);
        });
    }

    private JobExecution run(final Step step) throws Exception {
        final Job job = new JobBuilder("RETURN_FLOW_IT", jobRepository).start(step).build();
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
