package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.services.core.OrderPaymentConfirmationTransactionalDelegate;
import com.novatech.cybertech.services.core.StoreCreditService;
import com.novatech.cybertech.dto.data.DiscountContext;
import com.novatech.cybertech.dto.data.LoyaltyReward;
import com.novatech.cybertech.entities.enums.DiscountCalculationType;
import com.novatech.cybertech.exceptions.InsufficientLoyaltyPointsException;
import static org.mockito.ArgumentMatchers.eq;
import com.novatech.cybertech.services.core.LoyaltyService;
import com.novatech.cybertech.services.core.VatRateService;
import com.novatech.cybertech.dto.data.BankCardValidationDto;
import com.novatech.cybertech.dto.data.OrderValidationDto;
import com.novatech.cybertech.dto.request.order.OrderPlacingRequestDto;
import com.novatech.cybertech.dto.request.order.PriceCalculationRequestDto;
import com.novatech.cybertech.dto.response.order.PriceCalculationResultDto;
import com.novatech.cybertech.entities.CartEntity;
import com.novatech.cybertech.entities.CartItemEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.ProductEntity;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.entities.enums.ShippingType;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import com.novatech.cybertech.entities.valueObjects.DeliveryWindow;
import com.novatech.cybertech.utils.DeliveryEstimateUtils;
import com.novatech.cybertech.exceptions.BankCardNotFoundException;
import com.novatech.cybertech.exceptions.CartIsEmptyException;
import com.novatech.cybertech.exceptions.NotEnoughStockException;
import com.novatech.cybertech.exceptions.StockShortage;
import com.novatech.cybertech.exceptions.UserNotFoundException;
import com.novatech.cybertech.fixtures.builders.BankCardEntityBuilder;
import com.novatech.cybertech.fixtures.builders.CartEntityBuilder;
import com.novatech.cybertech.fixtures.builders.CartItemEntityBuilder;
import com.novatech.cybertech.fixtures.builders.ProductEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.fixtures.dto.OrderDtoFixtures;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.CartRepository;
import com.novatech.cybertech.repositories.BankCardRepository;
import com.novatech.cybertech.repositories.UserRepository;
import com.novatech.cybertech.services.core.DiscountCampaignService;
import com.novatech.cybertech.services.core.OrderPriceCalculationService;
import com.novatech.cybertech.services.core.StockService;
import com.novatech.cybertech.validator.core.OrderValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.novatech.cybertech.constants.CyberTechAppConstants.NO_DISCOUNT_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link OrderCreationTransactionalDelegateImp}.
 *
 * <p>Covers everything {@code OrderManagementServiceImp.placeOrder} used to test directly before
 * being split into a delegate — see {@code OrderManagementServiceImpTest.PlaceOrder} for the
 * orchestration-only tests (payment attempt, Stripe-infra-failure degradation, event publishing)
 * that stayed there.
 */
@ExtendWith(MockitoExtension.class)
class OrderCreationTransactionalDelegateImpTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private BankCardRepository bankCardRepository;
    @Mock
    private CartRepository cartRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private StockService stockService;
    @Mock
    private OrderValidator orderValidatorChain;
    @Mock
    private OrderPriceCalculationService orderPriceCalculationService;

    private OrderCreationTransactionalDelegateImp delegate;

    @Mock
    private DiscountCampaignService discountCampaignService;

    private String keycloakId;

    @Mock
    private LoyaltyService loyaltyService;

    /** Unstubbed: returns no rate, so every line is priced at the default 20 %. */
    @Mock
    private VatRateService vatRateService;

    @Mock
    private StoreCreditService storeCreditService;

    @Mock
    private OrderPaymentConfirmationTransactionalDelegate paymentConfirmationDelegate;

    @BeforeEach
    void setUp() {
        delegate = new OrderCreationTransactionalDelegateImp(
                userRepository, cartRepository, bankCardRepository, orderRepository, stockService, orderValidatorChain, orderPriceCalculationService, discountCampaignService, loyaltyService, vatRateService, storeCreditService, paymentConfirmationDelegate);
        keycloakId = "kc-" + UUID.randomUUID();

        lenient().when(orderPriceCalculationService.calculate(any(PriceCalculationRequestDto.class)))
                .thenReturn(PriceCalculationResultDto.builder()
                        .baseAmount(new BigDecimal("10.00"))
                        .discountAmount(BigDecimal.ZERO)
                        .finalAmount(new BigDecimal("10.00"))
                        .currencyCode(CurrencyCode.EUR)
                        .discountKey(NO_DISCOUNT_KEY)
                        .build());
    }

    private UserEntity userWithCart(final ProductEntity product, final int quantity) {
        final UserEntity user = UserEntityBuilder.aValidUserBuilder()
                .keycloakId(keycloakId)
                .build();
        lenient().when(bankCardRepository.findByUserEntity_Id(user.getId())).thenReturn(Optional.of(BankCardEntityBuilder.aValidBankCard()));
        final CartItemEntity item = CartItemEntityBuilder.aValidCartItemBuilder()
                .productEntity(product)
                .quantity(quantity)
                .build();
        final CartEntity cart = CartEntityBuilder.aValidCartBuilder()
                .userEntity(user)
                .cartItems(new ArrayList<>(List.of(item)))
                .build();
        lenient().when(cartRepository.findByUserEntity_Id(user.getId())).thenReturn(Optional.ofNullable(cart));
        return user;
    }

    private UserEntity userWithEmptyCart() {
        final UserEntity user = UserEntityBuilder.aValidUserBuilder()
                .keycloakId(keycloakId)
                .build();
        lenient().when(bankCardRepository.findByUserEntity_Id(user.getId())).thenReturn(Optional.of(BankCardEntityBuilder.aValidBankCard()));
        final CartEntity cart = CartEntityBuilder.aValidCartBuilder()
                .userEntity(user)
                .cartItems(new ArrayList<>())
                .build();
        lenient().when(cartRepository.findByUserEntity_Id(user.getId())).thenReturn(Optional.ofNullable(cart));
        return user;
    }

    private UserEntity userNoCart() {
        final UserEntity user = UserEntityBuilder.aValidUserBuilder()
                .keycloakId(keycloakId)
                .build();
        lenient().when(bankCardRepository.findByUserEntity_Id(user.getId())).thenReturn(Optional.of(BankCardEntityBuilder.aValidBankCard()));
        return user;
    }

    @Test
    @DisplayName("user missing in repo throws UserNotFoundException")
    void userMissing_throwsUserNotFound() {
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId))
                .isInstanceOf(UserNotFoundException.class);

        verifyNoInteractions(orderRepository, stockService);
    }

    @Test
    @DisplayName("user with null cart throws CartIsEmptyException (409 CART_IS_EMPTY)")
    void cartMissing_throwsCartIsEmpty() {
        final UserEntity user = userNoCart();
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId))
                .isInstanceOf(CartIsEmptyException.class);

        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("user with empty cart throws CartIsEmptyException (409 CART_IS_EMPTY)")
    void cartEmpty_throwsCartIsEmpty() {
        final UserEntity user = userWithEmptyCart();
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId))
                .isInstanceOf(CartIsEmptyException.class);

        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("user without a bank card throws BankCardNotFoundException before save")
    void noBankCard_throwsBankCardNotFound() {
        final ProductEntity product = ProductEntityBuilder.aValidProduct();
        final UserEntity user = userWithCart(product, 1);
        lenient().when(bankCardRepository.findByUserEntity_Id(user.getId())).thenReturn(Optional.empty());
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId))
                .isInstanceOf(BankCardNotFoundException.class);

        verify(orderRepository, never()).save(any());
        verifyNoInteractions(orderValidatorChain);
    }

    @Test
    @DisplayName("validator rejects -> exception bubbles, no save")
    void validatorRejects_propagates() {
        final ProductEntity product = ProductEntityBuilder.aValidProduct();
        final UserEntity user = userWithCart(product, 1);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        doThrow(new IllegalStateException("validator-fail")).when(orderValidatorChain).validate(any(OrderValidationDto.class));

        assertThatThrownBy(() -> delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId))
                .isInstanceOf(IllegalStateException.class);

        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("stock reservation fails -> NotEnoughStockException bubbles")
    void stockReservationFails_propagates() {
        final ProductEntity product = ProductEntityBuilder.aValidProduct();
        final UserEntity user = userWithCart(product, 1);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new NotEnoughStockException(new StockShortage(UUID.randomUUID(), 1, 0))).when(stockService).reserveStock(any(UUID.class), any());

        assertThatThrownBy(() -> delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId))
                .isInstanceOf(NotEnoughStockException.class);

        // Cart left intact: nothing was ordered, the customer keeps their items.
        assertThat(cartRepository.findByUserEntity_Id(user.getId()).orElseThrow().getCartItems()).hasSize(1);
    }

    @Test
    @DisplayName("cart is emptied in the creation transaction, and the order keeps the cart's items")
    void happyPath_emptiesCart_orderKeepsItems() {
        final ProductEntity product = ProductEntityBuilder.aValidProductBuilder().price(new BigDecimal("50.00")).build();
        final UserEntity user = userWithCart(product, 2);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        final OrderEntity result = delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId);

        assertThat(cartRepository.findByUserEntity_Id(user.getId()).orElseThrow().getCartItems()).isEmpty();
        assertThat(result.getOrderItemEntities()).singleElement()
                .satisfies(item -> {
                    assertThat(item.getProductEntity()).isEqualTo(product);
                    assertThat(item.getQuantity()).isEqualTo(2);
                });
    }

    @Test
    @DisplayName("VAT: each line is priced and frozen at its category's current rate, the order keeps the priced VAT")
    void vatRatesFrozenOnLinesAndVatOnOrder() {
        final ProductEntity product = ProductEntityBuilder.aValidProductBuilder().category("BOOK").price(new BigDecimal("50.00")).build();
        final UserEntity user = userWithCart(product, 2);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(vatRateService.currentRates(List.of(product))).thenReturn(Map.of("BOOK", new BigDecimal("5.50")));
        final List<VatBreakdownLine> breakdown = List.of(new VatBreakdownLine(new BigDecimal("5.50"),
                new BigDecimal("9.48"), new BigDecimal("0.52"), new BigDecimal("10.00")));
        when(orderPriceCalculationService.calculate(any(PriceCalculationRequestDto.class)))
                .thenReturn(PriceCalculationResultDto.builder()
                        .baseAmount(new BigDecimal("100.00")).discountAmount(new BigDecimal("90.00")).shippingCost(BigDecimal.ZERO)
                        .finalAmount(new BigDecimal("10.00")).currencyCode(CurrencyCode.EUR).discountKey(NO_DISCOUNT_KEY)
                        .totalExclTax(new BigDecimal("9.48")).totalVat(new BigDecimal("0.52")).vatBreakdown(breakdown)
                        .build());

        final OrderEntity result = delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId);

        final ArgumentCaptor<PriceCalculationRequestDto> priced = ArgumentCaptor.forClass(PriceCalculationRequestDto.class);
        verify(orderPriceCalculationService).calculate(priced.capture());
        assertThat(priced.getValue().getItems()).singleElement()
                .satisfies(item -> assertThat(item.getVatRate()).isEqualByComparingTo("5.50"));
        assertThat(result.getOrderItemEntities()).singleElement()
                .satisfies(item -> assertThat(item.getVatRate()).isEqualByComparingTo("5.50"));
        assertThat(result.getTotalExclTax()).isEqualByComparingTo("9.48");
        assertThat(result.getTotalVat()).isEqualByComparingTo("0.52");
        assertThat(result.getVatBreakdown()).isEqualTo(breakdown);
    }

    @Test
    @DisplayName("VAT: a category without a rate row is frozen at the default 20 %")
    void vatRateDefaultWhenCategoryHasNone() {
        final ProductEntity product = ProductEntityBuilder.aValidProductBuilder().price(new BigDecimal("50.00")).build();
        final UserEntity user = userWithCart(product, 1);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        final OrderEntity result = delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId);

        assertThat(result.getOrderItemEntities()).singleElement()
                .satisfies(item -> assertThat(item.getVatRate()).isEqualByComparingTo("20.00"));
    }

    @Test
    @DisplayName("happy path: validates, saves order, reserves stock, in order")
    void happyPath_validatesSavesReserves_inOrder() {
        final ProductEntity product = ProductEntityBuilder.aValidProductBuilder().price(new BigDecimal("50.00")).build();
        final UserEntity user = userWithCart(product, 2);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        final OrderEntity result = delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId);

        assertThat(result).isNotNull();
        assertThat(result.getUserEntity()).isEqualTo(user);

        final InOrder ord = inOrder(orderValidatorChain, orderRepository, stockService);
        ord.verify(orderValidatorChain).validate(any(OrderValidationDto.class));
        ord.verify(orderRepository).save(any(OrderEntity.class));
        ord.verify(stockService).reserveStock(any(UUID.class), any());
    }

    @Test
    @DisplayName("order validation receives only the bank-card expiry date")
    void validatorReceivesBankCardValidationData() {
        final ProductEntity product = ProductEntityBuilder.aValidProduct();
        final UserEntity user = userWithCart(product, 1);
        lenient().when(bankCardRepository.findByUserEntity_Id(user.getId())).thenReturn(Optional.of(BankCardEntityBuilder.aValidBankCardBuilder()
                .expiryDate("12/2035")
                .build()));
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId);

        final ArgumentCaptor<OrderValidationDto> validationDto = ArgumentCaptor.forClass(OrderValidationDto.class);
        verify(orderValidatorChain).validate(validationDto.capture());
        assertThat(validationDto.getValue().getBankCardValidationDto())
                .isEqualTo(BankCardValidationDto.builder().expiryDate("12/2035").build());
    }

    @Test
    @DisplayName("status of the saved order is AWAITING_PAYMENT")
    void savedOrderStatusIsAwaitingPayment() {
        final ProductEntity product = ProductEntityBuilder.aValidProduct();
        final UserEntity user = userWithCart(product, 1);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));

        final ArgumentCaptor<OrderEntity> cap = ArgumentCaptor.forClass(OrderEntity.class);
        when(orderRepository.save(cap.capture())).thenAnswer(inv -> inv.getArgument(0));

        delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId);

        assertThat(cap.getValue().getStatus()).isEqualTo(OrderStatus.AWAITING_PAYMENT);
    }

    @Test
    @DisplayName("useStoreCredit: the credit is spent up to the total; partial cover leaves the order AWAITING_PAYMENT for the card")
    void storeCredit_partial_spentAndCardPaysTheRest() {
        final ProductEntity product = ProductEntityBuilder.aValidProduct();
        final UserEntity user = userWithCart(product, 1);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(storeCreditService.spendOnOrder(any(), any())).thenAnswer(inv -> {
            inv.<OrderEntity>getArgument(0).setStoreCreditAmount(new BigDecimal("4.00"));
            return new BigDecimal("4.00");
        });

        final OrderEntity order = delegate.createAndReserveStock(
                OrderDtoFixtures.aValidPlaceOrderRequestBuilder().useStoreCredit(true).build(), keycloakId);

        verify(storeCreditService).spendOnOrder(order, new BigDecimal("10.00"));
        assertThat(order.getStatus()).isEqualTo(OrderStatus.AWAITING_PAYMENT);
        verifyNoInteractions(paymentConfirmationDelegate);
    }

    @Test
    @DisplayName("useStoreCredit covering the total: PAID at once through the webhook's transition, after the stock reservation")
    void storeCredit_full_markedPaid() {
        final ProductEntity product = ProductEntityBuilder.aValidProduct();
        final UserEntity user = userWithCart(product, 1);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(storeCreditService.spendOnOrder(any(), any())).thenAnswer(inv -> {
            inv.<OrderEntity>getArgument(0).setStoreCreditAmount(new BigDecimal("10.00"));
            return new BigDecimal("10.00");
        });

        final OrderEntity order = delegate.createAndReserveStock(
                OrderDtoFixtures.aValidPlaceOrderRequestBuilder().useStoreCredit(true).build(), keycloakId);

        final InOrder inOrder = inOrder(stockService, paymentConfirmationDelegate);
        inOrder.verify(stockService).reserveStock(any(), any());
        inOrder.verify(paymentConfirmationDelegate).markPaidWithinTransaction(order);
    }

    @Test
    @DisplayName("without useStoreCredit: the store credit is never touched")
    void noStoreCredit_untouched() {
        final ProductEntity product = ProductEntityBuilder.aValidProduct();
        final UserEntity user = userWithCart(product, 1);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId);

        verifyNoInteractions(storeCreditService, paymentConfirmationDelegate);
    }

    @Test
    @DisplayName("total computed via OrderPriceCalculationService and saved as Money.EUR")
    void totalAmountComputedAndEurByDefault() {
        final ProductEntity product = ProductEntityBuilder.aValidProductBuilder().price(new BigDecimal("12.50")).build();
        final UserEntity user = userWithCart(product, 3);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(orderPriceCalculationService.calculate(any(PriceCalculationRequestDto.class)))
                .thenReturn(PriceCalculationResultDto.builder()
                        .baseAmount(new BigDecimal("37.50"))
                        .discountAmount(BigDecimal.ZERO)
                        .finalAmount(new BigDecimal("37.50"))
                        .currencyCode(CurrencyCode.EUR)
                        .discountKey(NO_DISCOUNT_KEY)
                        .build());

        final ArgumentCaptor<OrderEntity> cap = ArgumentCaptor.forClass(OrderEntity.class);
        when(orderRepository.save(cap.capture())).thenAnswer(inv -> inv.getArgument(0));

        delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId);

        final OrderEntity saved = cap.getValue();
        assertThat(saved.getTotalAmount().getAmount()).isEqualByComparingTo("37.50");
        assertThat(saved.getTotalAmount().getCurrencyCode()).isEqualTo(CurrencyCode.EUR);
    }

    @Test
    @DisplayName("estimated delivery dates set from the priced option's delivery window, counted from orderDate")
    void estimatedDeliveryDatesFromPricedWindow() {
        final ProductEntity product = ProductEntityBuilder.aValidProduct();
        final UserEntity user = userWithCart(product, 1);
        final DeliveryWindow window = new DeliveryWindow(2, 3, null);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(orderPriceCalculationService.calculate(any(PriceCalculationRequestDto.class)))
                .thenReturn(PriceCalculationResultDto.builder()
                        .baseAmount(new BigDecimal("10.00"))
                        .discountAmount(BigDecimal.ZERO)
                        .finalAmount(new BigDecimal("10.00"))
                        .currencyCode(CurrencyCode.EUR)
                        .discountKey(NO_DISCOUNT_KEY)
                        .deliveryWindow(window)
                        .build());
        final ArgumentCaptor<OrderEntity> cap = ArgumentCaptor.forClass(OrderEntity.class);
        when(orderRepository.save(cap.capture())).thenAnswer(inv -> inv.getArgument(0));

        delegate.createAndReserveStock(OrderDtoFixtures.aValidPlaceOrderRequest(), keycloakId);

        final OrderEntity saved = cap.getValue();
        final DeliveryEstimateUtils.DeliveryEstimate expected = DeliveryEstimateUtils.estimate(window, saved.getOrderDate());
        assertThat(saved.getEstimatedDeliveryFrom()).isEqualTo(expected.from());
        assertThat(saved.getEstimatedDeliveryTo()).isEqualTo(expected.to());
    }

    @Test
    @DisplayName("SHIPPING-INT: forwards shippingProvider + shippingType to OrderPriceCalculationService")
    void forwardsShippingProviderAndTypeToPriceCalc() {
        final ProductEntity product = ProductEntityBuilder.aValidProduct();
        final UserEntity user = userWithCart(product, 1);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        final OrderPlacingRequestDto req = OrderDtoFixtures.aValidPlaceOrderRequestBuilder()
                .shippingProvider(ShippingProvider.FEDEX)
                .shippingType(ShippingType.EXPRESS)
                .build();

        delegate.createAndReserveStock(req, keycloakId);

        final ArgumentCaptor<PriceCalculationRequestDto> cap = ArgumentCaptor.forClass(PriceCalculationRequestDto.class);
        verify(orderPriceCalculationService).calculate(cap.capture());
        assertThat(cap.getValue().getShippingProvider()).isEqualTo(ShippingProvider.FEDEX);
        assertThat(cap.getValue().getShippingType()).isEqualTo(ShippingType.EXPRESS);
    }

    @Test
    @DisplayName("loyalty reward: priced with its terms, keyed LOYALTY_<tier>, points spent after the save and before the stock")
    void loyaltyReward_pricedWithItsTerms_pointsSpentAfterSave() {
        final ProductEntity product = ProductEntityBuilder.aValidProductBuilder().price(new BigDecimal("50.00")).build();
        final UserEntity user = userWithCart(product, 2);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        final DiscountContext terms = DiscountContext.builder().discountKey("LOYALTY_GOLD")
                .calculationType(DiscountCalculationType.FIXED_AMOUNT).fixedAmount(new BigDecimal("25.00")).build();
        final LoyaltyReward reward = new LoyaltyReward("GOLD", 2_500, terms);
        when(loyaltyService.resolveReward(user, "GOLD", NO_DISCOUNT_KEY)).thenReturn(reward);
        final PriceCalculationResultDto price = PriceCalculationResultDto.builder()
                .baseAmount(new BigDecimal("100.00")).discountAmount(new BigDecimal("25.00")).shippingCost(new BigDecimal("15.00"))
                .finalAmount(new BigDecimal("90.00")).currencyCode(CurrencyCode.EUR).discountKey("LOYALTY_GOLD").appliedDiscount(terms).build();
        final ArgumentCaptor<PriceCalculationRequestDto> priced = ArgumentCaptor.forClass(PriceCalculationRequestDto.class);
        when(orderPriceCalculationService.calculate(priced.capture(), eq(terms))).thenReturn(price);

        final OrderEntity result = delegate.createAndReserveStock(
                OrderDtoFixtures.aValidPlaceOrderRequestBuilder().loyaltyTierKey("GOLD").build(), keycloakId);

        assertThat(priced.getValue().getDiscountKey()).isEqualTo("LOYALTY_GOLD");
        assertThat(result.getDiscountKey()).isEqualTo("LOYALTY_GOLD");
        assertThat(result.getLoyaltyTierKey()).isEqualTo("GOLD");
        assertThat(result.getLoyaltyPointsSpent()).isEqualTo(2_500);
        assertThat(result.getDiscountTerms().getFixedAmount()).isEqualByComparingTo("25.00");
        assertThat(result.getDiscountAmount()).isEqualByComparingTo("25.00");
        verify(orderPriceCalculationService, never()).calculate(any(PriceCalculationRequestDto.class));
        final InOrder ord = inOrder(loyaltyService, orderRepository, stockService);
        ord.verify(loyaltyService).checkRewardApplicable(reward, price);
        ord.verify(orderRepository).save(any(OrderEntity.class));
        ord.verify(loyaltyService).redeem(result);
        ord.verify(stockService).reserveStock(any(UUID.class), any());
    }

    @Test
    @DisplayName("reward refused (e.g. not enough points): nothing priced, saved or reserved")
    void loyaltyRewardRefused_nothingSaved() {
        final UserEntity user = userWithCart(ProductEntityBuilder.aValidProduct(), 1);
        when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
        when(loyaltyService.resolveReward(user, "GOLD", NO_DISCOUNT_KEY))
                .thenThrow(new InsufficientLoyaltyPointsException("Reward GOLD costs 2500 point(s), 10 available"));

        assertThatThrownBy(() -> delegate.createAndReserveStock(
                OrderDtoFixtures.aValidPlaceOrderRequestBuilder().loyaltyTierKey("GOLD").build(), keycloakId))
                .isInstanceOf(InsufficientLoyaltyPointsException.class);
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(stockService);
        assertThat(cartRepository.findByUserEntity_Id(user.getId()).orElseThrow().getCartItems()).hasSize(1);
    }
}
