package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.data.LoyaltyReward;
import com.novatech.cybertech.services.core.LoyaltyService;
import com.github.f4b6a3.uuid.UuidCreator;
import com.novatech.cybertech.dto.request.order.OrderPlacingRequestDto;
import com.novatech.cybertech.dto.request.order.PriceCalculationRequestDto;
import com.novatech.cybertech.dto.response.order.PriceCalculationResultDto;
import com.novatech.cybertech.entities.CartEntity;
import com.novatech.cybertech.entities.CartItemEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.OrderItemEntity;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.valueObjects.Address;
import com.novatech.cybertech.entities.valueObjects.DiscountTermsSnapshot;
import com.novatech.cybertech.exceptions.UserNotFoundException;
import com.novatech.cybertech.repositories.BankCardRepository;
import com.novatech.cybertech.repositories.CartRepository;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.UserRepository;
import com.novatech.cybertech.services.core.DiscountCampaignService;
import com.novatech.cybertech.services.core.OrderCreationTransactionalDelegate;
import com.novatech.cybertech.services.core.OrderPriceCalculationService;
import com.novatech.cybertech.services.core.OrderPaymentConfirmationTransactionalDelegate;
import com.novatech.cybertech.services.core.StockService;
import com.novatech.cybertech.services.core.StoreCreditService;
import com.novatech.cybertech.services.core.VatRateService;
import com.novatech.cybertech.utils.OrderPaymentUtils;
import com.novatech.cybertech.utils.OrderPricingUtils;
import com.novatech.cybertech.validator.core.OrderValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Transactional inner half of the placeOrder design. See
 * {@link OrderCreationTransactionalDelegate} for the full "why a separate bean" rationale.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderCreationTransactionalDelegateImp implements OrderCreationTransactionalDelegate {

    private static final String EMPTY_CART_MESSAGE = "Cannot place order: Cart is empty";

    private final UserRepository userRepository;
    private final CartRepository cartRepository;
    private final BankCardRepository bankCardRepository;
    private final OrderRepository orderRepository;
    private final StockService stockService;
    private final OrderValidator orderValidatorChain;
    private final OrderPriceCalculationService orderPriceCalculationService;
    private final DiscountCampaignService discountCampaignService;
    private final LoyaltyService loyaltyService;
    private final VatRateService vatRateService;
    private final StoreCreditService storeCreditService;
    private final OrderPaymentConfirmationTransactionalDelegate paymentConfirmationDelegate;

    @Override
    @Transactional
    public OrderEntity createAndReserveStock(final OrderPlacingRequestDto req, final String keycloakId) {

        final UserEntity user = userRepository.findByKeycloakId(keycloakId).orElseThrow(() -> new UserNotFoundException("User not found"));

        final CartEntity cart = cartRepository.findByUserEntity_Id(user.getId()).orElse(null);
        final List<CartItemEntity> cartItems = OrderPricingUtils.requireCartItems(cart, EMPTY_CART_MESSAGE);

        final Map<UUID, Integer> quantities = cartItems.stream().collect(Collectors.toMap(item -> item.getProductEntity().getUuid(), CartItemEntity::getQuantity));

        OrderManagementServiceImp.validateUserBeforeProcessingPayment(orderValidatorChain, bankCardRepository, user);

        final UUID orderUuid = UuidCreator.getTimeOrderedEpoch();

        // Price is read live from the product here — the cart itself carries no frozen price
        // (see CartItemEntity) — this is the moment the price actually gets locked in for the
        // order, at time of purchase rather than at time of add-to-cart. Same request as the
        // order quote (OrderManagementService#quote), so a quote matches the order placed after it.
        // A loyalty reward replaces the campaign (never both) and is priced with its own terms.
        // VAT rates too are the categories' current ones, frozen on each order line below.
        final LoyaltyReward reward = loyaltyService.resolveReward(user, req.getLoyaltyTierKey(), req.getDiscountKey());
        final Map<String, BigDecimal> vatRates = vatRateService.currentRates(cartItems.stream().map(CartItemEntity::getProductEntity).toList());
        final PriceCalculationRequestDto priceRequest = OrderPricingUtils.cartPriceRequest(cartItems, vatRates,
                OrderPricingUtils.effectiveDiscountKey(reward, req.getDiscountKey()), req.getShippingProvider(), req.getShippingType());

        final PriceCalculationResultDto priceResult = OrderPricingUtils.priceCart(orderPriceCalculationService, priceRequest, reward);
        loyaltyService.checkRewardApplicable(reward, priceResult);
        // One user has one cart and placing an order empties it in this transaction, so two
        // concurrent placements of the same user cannot both pass this count (see below).
        discountCampaignService.checkUsageLimit(user, priceResult);
        log.info("Order {}: {} line(s) from cart {}, subtotal {} - discount {} + shipping {} = total {} EUR, VAT {} (discountKey={}, shipping={} {})",
                orderUuid, cartItems.size(), cart.getUuid(), priceResult.getBaseAmount(), priceResult.getDiscountAmount(),
                priceResult.getShippingCost(), priceResult.getFinalAmount(), priceResult.getTotalVat(), priceResult.getDiscountKey(),
                req.getShippingProvider(), req.getShippingType());

        final List<OrderItemEntity> orderItems = cartItems.stream()
                .map(item -> OrderItemEntity.builder()
                        .unitPrice(item.getProductEntity().getPrice())
                        .quantity(item.getQuantity())
                        .subtotal(item.getProductEntity().getPrice().multiply(BigDecimal.valueOf(item.getQuantity())))
                        .vatRate(OrderPricingUtils.vatRateOf(vatRates, item.getProductEntity()))
                        .productName(item.getProductEntity().getName())
                        .productEntity(item.getProductEntity())
                        .build())
                .collect(Collectors.toList());

        final OrderEntity order = OrderEntity.builder()
                .uuid(orderUuid)
                .userEntity(user)
                .orderItemEntities(orderItems)
                .discountKey(priceResult.getDiscountKey())
                .discountTerms(DiscountTermsSnapshot.from(priceResult.getAppliedDiscount()))
                .loyaltyTierKey(reward != null ? reward.tierKey() : null)
                .loyaltyPointsSpent(reward != null ? reward.requiredPoints() : null)
                .status(OrderStatus.CREATED)
                .orderDate(LocalDateTime.now())
                .shippingProvider(req.getShippingProvider())
                .shippingType(req.getShippingType())
                .shippingAddress(Address.builder()
                        .street(req.getShippingStreet())
                        .city(req.getShippingCity())
                        .zipCode(req.getShippingZipCode())
                        .country(req.getShippingCountry())
                        .build())
                .build();

        OrderPricingUtils.applyPriceBreakdown(order, priceResult);
        OrderPricingUtils.applyDeliveryEstimate(order, priceResult);

        // Lier les items à la commande pour que la clé étrangère orderId soit peuplée lors du save
        orderItems.forEach(item -> item.setOrderEntity(order));

        order.setStatus(OrderStatus.AWAITING_PAYMENT);
        final OrderEntity savedOrder = orderRepository.save(order);

        // Spend the reward's points now, in this transaction: a failure below rolls them back too.
        loyaltyService.redeem(savedOrder);
        // Same for the store credit, a means of payment: the card is charged only the rest.
        if (req.isUseStoreCredit()) {
            storeCreditService.spendOnOrder(savedOrder, savedOrder.getTotalAmount().getAmount());
            orderRepository.save(savedOrder);
        }

        // Reserve stock (throws -> this transaction rolls back, nothing committed).
        stockService.reserveStock(orderUuid, quantities);

        // The cart has now become this order: empty it in the SAME transaction, so it commits
        // (or rolls back, e.g. on NotEnoughStockException above) together with the order. It is
        // no longer cleared by the payment-success webhook, which also fired for an updateOrder
        // complement and wiped whatever unrelated items the customer had put in their cart since.
        // Emptying it here also means a second placeOrder racing this one (double click) finds
        // no items to order: orphanRemoval deletes these rows at commit, and the loser's own
        // delete of the same rows fails instead of creating and charging a duplicate order.
        // A declined payment leaves the order retryable (retryPayment/updateOrder work off the
        // order's own items, not the cart). The Redis cart cache is refreshed by the caller once
        // this transaction has committed — see OrderManagementServiceImp#placeOrder.
        cart.getCartItems().clear();
        log.info("Order {} saved as AWAITING_PAYMENT, stock reserved, cart {} emptied", orderUuid, cart.getUuid());

        // Paid in full by store credit: no PaymentIntent, PAID now through the same transition as
        // the payment webhook (stock committed — a Redis write, hence last — and notification).
        if (OrderPaymentUtils.storeCreditOf(savedOrder).signum() > 0 && OrderPaymentUtils.cardAmountDue(savedOrder).signum() == 0) {
            paymentConfirmationDelegate.markPaidWithinTransaction(savedOrder);
        }

        return savedOrder;
    }
}
