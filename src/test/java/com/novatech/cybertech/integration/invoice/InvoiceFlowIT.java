package com.novatech.cybertech.integration.invoice;

import com.novatech.cybertech.TestcontainersConfiguration;
import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.ProductEntity;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.entities.valueObjects.Money;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.OrderItemEntityBuilder;
import com.novatech.cybertech.fixtures.builders.ProductEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.fixtures.support.TestDataCleaner;
import com.novatech.cybertech.repositories.InvoiceRepository;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.ProductRepository;
import com.novatech.cybertech.repositories.UserRepository;
import com.novatech.cybertech.services.core.S3Service;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static com.novatech.cybertech.fixtures.support.JwtTestUtils.jwtAdmin;
import static com.novatech.cybertech.fixtures.support.JwtTestUtils.jwtUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Shipping step → invoice issued in the shipping transaction → PDF rendered after commit and stored
 * (S3 replaced by an in-memory map) → listed and downloaded by its owner only.
 */
@Testcontainers
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("InvoiceFlowIT — invoice at shipping, PDF, owner-only download, gapless numbers")
class InvoiceFlowIT {

    private static final String SHIP_STEP = "ShipAllAwaitingShippingOrdersTasklet";
    private static final String MY_INVOICES = "/api/v1/services/invoices/mine";
    private static final String INVOICE_PDF = "/api/v1/services/invoices/{uuid}/pdf";
    private static final String ADMIN_INVOICES = "/api/v1/services/admin/invoices";

    @Autowired private MockMvc mockMvc;
    @Autowired private JobRepository jobRepository;
    @Autowired private JobLauncher jobLauncher;
    @Autowired @Qualifier(SHIP_STEP) private Step shipStep;
    @Autowired private UserRepository userRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private InvoiceRepository invoiceRepository;
    @Autowired private TestDataCleaner testDataCleaner;
    @Autowired private TransactionTemplate transactionTemplate;

    @MockitoBean private S3Service s3Service;

    private final Map<String, byte[]> bucket = new ConcurrentHashMap<>();

    @BeforeEach
    void setUp() {
        testDataCleaner.wipe();
        bucket.clear();
        doAnswer(call -> bucket.put(call.getArgument(1), call.getArgument(2)))
                .when(s3Service).putObject(anyString(), anyString(), any(byte[].class), anyString());
        when(s3Service.getObject(anyString(), anyString())).thenAnswer(call -> bucket.get(call.<String>getArgument(1)));
    }

    @Test
    @DisplayName("shipping issues the invoice, stores its PDF; the owner lists and downloads it, another user gets 404")
    void invoiceIssuedAtShippingAndDownloadedByItsOwner() throws Exception {
        final UserEntity owner = seedUser();
        final UUID orderUuid = seedPaidOrder(owner);

        assertStepCompleted(runShipStep());

        final OrderEntity shipped = orderRepository.findByUuid(orderUuid).orElseThrow();
        assertThat(shipped.getStatus()).isEqualTo(OrderStatus.SHIPPED);
        final String number = "FA-%d-000001".formatted(LocalDate.now().getYear());
        assertThat(shipped.getInvoiceNumber()).isEqualTo(number);
        final InvoiceEntity invoice = invoiceRepository.findByUuid(shipped.getInvoiceUuid()).orElseThrow();
        assertThat(invoice.getNumber()).isEqualTo(number);
        assertThat(invoice.getTotalInclTax()).isEqualByComparingTo("520.00");
        assertThat(invoice.getTotalExclTax()).isEqualByComparingTo("433.33");
        assertThat(invoice.getTotalVat()).isEqualByComparingTo("86.67");
        assertThat(invoice.getLines()).extracting("designation").containsExactly("Laptop IT", "Mouse IT");
        assertThat(invoice.getPdfKey()).isEqualTo("invoices/%d/%s.pdf".formatted(LocalDate.now().getYear(), number));
        assertThat(invoice.getPdfSha256()).hasSize(64);

        mockMvc.perform(get(MY_INVOICES).with(jwtUser(owner.getKeycloakId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].number").value(number))
                .andExpect(jsonPath("$.content[0].orderUuid").value(orderUuid.toString()))
                .andExpect(jsonPath("$.content[0].pdfAvailable").value(true));

        final byte[] pdf = mockMvc.perform(get(INVOICE_PDF, invoice.getUuid()).with(jwtUser(owner.getKeycloakId())))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"" + number + ".pdf\""))
                .andReturn().getResponse().getContentAsByteArray();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(new PDFTextStripper().getText(document)).contains(number).contains("Laptop IT");
        }

        final UserEntity stranger = seedUser();
        mockMvc.perform(get(INVOICE_PDF, invoice.getUuid()).with(jwtUser(stranger.getKeycloakId())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INVOICE_NOT_FOUND"));
        mockMvc.perform(get(MY_INVOICES).with(jwtUser(stranger.getKeycloakId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
        mockMvc.perform(get(INVOICE_PDF, invoice.getUuid()).with(jwtAdmin("kc-admin")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("three orders shipped in one run: numbers 1, 2, 3 without gap, all listed by the admin")
    void numbersAreGapless() throws Exception {
        final UserEntity owner = seedUser();
        seedPaidOrder(owner);
        seedPaidOrder(owner);
        seedPaidOrder(owner);

        assertStepCompleted(runShipStep());

        final int year = LocalDate.now().getYear();
        assertThat(invoiceRepository.findAll()).extracting(InvoiceEntity::getNumber)
                .containsExactlyInAnyOrder("FA-%d-000001".formatted(year), "FA-%d-000002".formatted(year),
                        "FA-%d-000003".formatted(year));
        mockMvc.perform(get(ADMIN_INVOICES).with(jwtAdmin("kc-admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(3));
    }

    @Test
    @DisplayName("an order shipped twice by two runs keeps a single invoice")
    void secondRunIssuesNoSecondInvoice() throws Exception {
        seedPaidOrder(seedUser());

        assertStepCompleted(runShipStep());
        assertStepCompleted(runShipStep());

        assertThat(invoiceRepository.count()).isEqualTo(1);
    }

    private UserEntity seedUser() {
        return userRepository.save(UserEntityBuilder.aValidUserBuilder()
                .email("invoice-it+" + UUID.randomUUID() + "@example.com")
                .keycloakId("kc-" + UUID.randomUUID())
                .build());
    }

    /** PAID order, past its modification window: 1 laptop at 500 and 1 mouse at 20, VAT 20 % frozen. */
    private UUID seedPaidOrder(final UserEntity user) {
        return transactionTemplate.execute(tx -> {
            final ProductEntity laptop = productRepository.save(ProductEntityBuilder.aValidProductBuilder()
                    .name("Laptop " + UUID.randomUUID()).build());
            final ProductEntity mouse = productRepository.save(ProductEntityBuilder.aValidProductBuilder()
                    .name("Mouse " + UUID.randomUUID()).build());
            final OrderEntity order = OrderEntityBuilder.aValidOrderBuilder()
                    .userEntity(userRepository.findById(user.getId()).orElseThrow())
                    .status(OrderStatus.PAID)
                    .paidAt(LocalDateTime.now().minusHours(1))
                    .totalAmount(new Money(new BigDecimal("520.00"), CurrencyCode.EUR))
                    .totalExclTax(new BigDecimal("433.33"))
                    .totalVat(new BigDecimal("86.67"))
                    .vatBreakdown(List.of(new VatBreakdownLine(new BigDecimal("20.00"), new BigDecimal("433.33"),
                            new BigDecimal("86.67"), new BigDecimal("520.00"))))
                    .orderItemEntities(new ArrayList<>())
                    .build();
            order.getOrderItemEntities().add(OrderItemEntityBuilder.aValidOrderItemBuilder().orderEntity(order)
                    .productEntity(laptop).productName("Laptop IT").quantity(1).unitPrice(new BigDecimal("500.00"))
                    .subtotal(new BigDecimal("500.00")).vatRate(new BigDecimal("20.00")).build());
            order.getOrderItemEntities().add(OrderItemEntityBuilder.aValidOrderItemBuilder().orderEntity(order)
                    .productEntity(mouse).productName("Mouse IT").quantity(1).unitPrice(new BigDecimal("20.00"))
                    .subtotal(new BigDecimal("20.00")).vatRate(new BigDecimal("20.00")).build());
            return orderRepository.save(order).getUuid();
        });
    }

    private JobExecution runShipStep() throws Exception {
        final Job job = new JobBuilder("INVOICE_FLOW_IT", jobRepository).start(shipStep).build();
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
