package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.events.ReturnRefundedEvent;
import com.novatech.cybertech.entities.enums.RefundMethod;
import com.novatech.cybertech.services.core.StoreCreditService;
import com.novatech.cybertech.dto.data.ReturnRefund;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.OrderItemEntity;
import com.novatech.cybertech.entities.ReturnItemEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.ReturnInspectionDecision;
import com.novatech.cybertech.entities.enums.ReturnReason;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.entities.valueObjects.Money;
import com.novatech.cybertech.events.ReturnAcceptedEvent;
import com.novatech.cybertech.events.ReturnRefusedEvent;
import com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException;
import com.novatech.cybertech.exceptions.ReturnRequestNotFoundException;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.OrderItemEntityBuilder;
import com.novatech.cybertech.fixtures.builders.PaymentEntityBuilder;
import com.novatech.cybertech.fixtures.builders.ProductEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.mappers.entity.ReturnRequestMapper;
import com.novatech.cybertech.mappers.entity.ReturnRequestMapperImpl;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.services.core.CreditNoteService;
import com.novatech.cybertech.services.core.LoyaltyService;
import com.novatech.cybertech.services.core.StockService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static java.time.temporal.ChronoUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReturnSettlementTransactionalDelegateImpTest {

    private static final BigDecimal VAT_20 = new BigDecimal("20.00");
    private static final UUID LAPTOP_PRODUCT = UUID.randomUUID();
    private static final UUID MOUSE_PRODUCT = UUID.randomUUID();

    @Mock private OrderRepository orderRepository;
    @Mock private ReturnRequestRepository returnRequestRepository;
    @Spy private ReturnRequestMapper returnRequestMapper = new ReturnRequestMapperImpl();
    @Mock private StockService stockService;
    @Mock private LoyaltyService loyaltyService;
    @Mock private CreditNoteService creditNoteService;
    @Mock private StoreCreditService storeCreditService;
    @Mock private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private ReturnSettlementTransactionalDelegateImp delegate;

    private OrderEntity order;
    private OrderItemEntity laptop;
    private OrderItemEntity mouse;
    private List<ReturnRequestEntity> returnsOfTheOrder;

    @BeforeEach
    void setUp() {
        laptop = OrderItemEntityBuilder.aValidOrderItemBuilder().id(10L).quantity(2).unitPrice(new BigDecimal("500.00")).vatRate(VAT_20)
                .productEntity(ProductEntityBuilder.aValidProductBuilder().uuid(LAPTOP_PRODUCT).build()).build();
        mouse = OrderItemEntityBuilder.aValidOrderItemBuilder().id(11L).quantity(1).unitPrice(new BigDecimal("20.00")).vatRate(VAT_20)
                .productEntity(ProductEntityBuilder.aValidProductBuilder().uuid(MOUSE_PRODUCT).build()).build();
        order = OrderEntityBuilder.aValidOrderBuilder().id(100L).status(OrderStatus.DELIVERED)
                .shippingCost(new BigDecimal("10.00"))
                .orderItemEntities(new ArrayList<>(List.of(laptop, mouse)))
                .build();
        order.getPaymentAttempts().add(PaymentEntityBuilder.aValidPaymentBuilder().id(1L)
                .amount(new Money(new BigDecimal("1030.00"), CurrencyCode.EUR)).orderEntity(order).build());
        returnsOfTheOrder = new ArrayList<>();
        when(orderRepository.lockByUuid(order.getUuid())).thenReturn(Optional.of(order));
        when(returnRequestRepository.findByOrder_Id(100L)).thenReturn(returnsOfTheOrder);
        when(returnRequestRepository.saveAndFlush(any(ReturnRequestEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void acceptWithdrawal_partial_refundsTheUnitsRestocksAndRemovesThePoints() {
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 1));

        final ReturnRequestResponseDto response = inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        assertThat(response.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
        assertThat(response.getRefundAmount()).isEqualByComparingTo("500.00");
        assertThat(response.getRefundShippingAmount()).isEqualByComparingTo("0.00");
        assertThat(response.isTotalReturn()).isFalse();
        assertThat(response.getVatBreakdown()).singleElement().satisfies(vat -> {
            assertThat(vat.rate()).isEqualByComparingTo(VAT_20);
            assertThat(vat.amountInclTax()).isEqualByComparingTo("500.00");
        });
        assertThat(response.getItems()).allSatisfy(line -> assertThat(line.getRestocked()).isTrue());
        assertThat(returnRequest.getInspectedAt()).isCloseTo(LocalDateTime.now(), within(5, SECONDS));
        assertThat(returnRequest.getAcceptedAt()).isEqualTo(returnRequest.getInspectedAt());
        verify(stockService).restock(Map.of(LAPTOP_PRODUCT, 1));
        verify(loyaltyService).removeReturnedPoints(eq(returnRequest), eq(BigDecimal.ZERO));
        verify(loyaltyService, never()).restoreRedeemedPoints(any());
        assertThat(publishedEvent()).isInstanceOf(ReturnAcceptedEvent.class);
        // Credit note in the same transaction, with the refund frozen on the return, split per line.
        final ArgumentCaptor<ReturnRefund> refund = ArgumentCaptor.forClass(ReturnRefund.class);
        verify(creditNoteService).issueForReturn(eq(order), eq(returnRequest), refund.capture());
        assertThat(refund.getValue().refundAmount()).isEqualByComparingTo("500.00");
        assertThat(refund.getValue().lines()).singleElement().satisfies(line -> {
            assertThat(line.quantity()).isEqualTo(1);
            assertThat(line.amountInclTax()).isEqualByComparingTo("500.00");
        });
        // Card refund (default): REFUNDED later, on charge.refunded; no store credit.
        assertThat(returnRequest.getRefundedAt()).isNull();
        verifyNoInteractions(storeCreditService);
    }

    @Test
    void accept_storeCredit_creditsTheBalanceAndIsRefundedAtOnce_withoutStripe() {
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 1));
        returnRequest.setRefundMethod(RefundMethod.STORE_CREDIT);

        final ReturnRequestResponseDto response = inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        assertThat(response.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        assertThat(response.getRefundMethod()).isEqualTo(RefundMethod.STORE_CREDIT);
        assertThat(returnRequest.getRefundAmount()).isEqualByComparingTo("500.00");
        assertThat(returnRequest.getRefundedAt()).isEqualTo(returnRequest.getAcceptedAt());
        assertThat(returnRequest.getRefundRequestedAt()).isNull();
        assertThat(order.getReturnedAmount()).isEqualByComparingTo("500.00");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        verify(creditNoteService).issueForReturn(eq(order), eq(returnRequest), any(ReturnRefund.class));
        verify(storeCreditService).creditForReturn(returnRequest);
        verify(orderRepository).save(order);
        // ReturnRefundedEvent only: no ReturnAcceptedEvent, so no Stripe refund is requested.
        assertThat(publishedEvent()).isInstanceOf(ReturnRefundedEvent.class);
    }

    @Test
    void accept_storeCredit_totalReturn_closesTheOrder() {
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 2), item(mouse, 1));
        returnRequest.setRefundMethod(RefundMethod.STORE_CREDIT);

        inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.RETURNED);
        assertThat(order.getReturnedAmount()).isEqualByComparingTo("1030.00");
    }

    @Test
    void accept_afterAReturnRefundedAsStoreCredit_takesOnlyWhatIsLeftPaid() {
        // The earlier return never went through Stripe: the card still shows 1030 paid.
        final ReturnRequestEntity earlier = aReturn(2L, ReturnStatus.REFUNDED, ReturnReason.WITHDRAWAL, item(laptop, 1));
        earlier.setRefundMethod(RefundMethod.STORE_CREDIT);
        earlier.setRefundAmount(new BigDecimal("500.00"));
        earlier.setRefundShippingAmount(BigDecimal.ZERO);
        returnsOfTheOrder.add(earlier);
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 1), item(mouse, 1));

        inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        assertThat(returnRequest.isTotalReturn()).isTrue();
        assertThat(returnRequest.getRefundAmount()).isEqualByComparingTo("530.00");
    }

    // ---- Lot C2b: order paid in part (or in full) by store credit ----

    @Test
    void accept_card_orderPaidInPartByStoreCredit_partialReturn_takesTheCardFirst() {
        paidByCardAndStoreCredit("730.00", "300.00");
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 1));

        final ReturnRequestResponseDto response = inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        assertThat(response.getRefundAmount()).isEqualByComparingTo("500.00");
        assertThat(response.getStoreCreditRestoredAmount()).isNull();
        verify(storeCreditService, never()).restoreForOrder(any(), any());
        assertThat(order.getStoreCreditAmount()).isEqualByComparingTo("300.00");
        assertThat(publishedEvent()).isInstanceOf(ReturnAcceptedEvent.class);
    }

    @Test
    void accept_card_orderPaidInPartByStoreCredit_totalReturn_givesTheStoreCreditPartBack() {
        paidByCardAndStoreCredit("730.00", "300.00");
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 2), item(mouse, 1));

        final ReturnRequestResponseDto response = inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        // The whole order is refunded: 730 on the card (after commit), 300 back to the store credit now.
        assertThat(response.getStatus()).isEqualTo(ReturnStatus.ACCEPTED);
        assertThat(response.getRefundAmount()).isEqualByComparingTo("1030.00");
        assertThat(response.getStoreCreditRestoredAmount()).isEqualByComparingTo("300.00");
        verify(storeCreditService).restoreForOrder(order, new BigDecimal("300.00"));
        assertThat(order.getStoreCreditAmount()).isEqualByComparingTo("0.00");
        assertThat(returnRequest.getRefundedAt()).isNull();
        assertThat(publishedEvent()).isInstanceOf(ReturnAcceptedEvent.class);
    }

    @Test
    void accept_card_secondReturn_afterTheCardPartIsUsedUp_goesBackToTheStoreCredit() {
        paidByCardAndStoreCredit("730.00", "300.00");
        final ReturnRequestEntity earlier = aReturn(2L, ReturnStatus.ACCEPTED, ReturnReason.WITHDRAWAL, item(laptop, 1));
        earlier.setRefundAmount(new BigDecimal("500.00"));
        earlier.setRefundShippingAmount(BigDecimal.ZERO);
        returnsOfTheOrder.add(earlier);
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 1));

        inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        // 730 card - 500 still owed by the earlier return = 230 on the card, 270 back to the store credit.
        assertThat(returnRequest.getRefundAmount()).isEqualByComparingTo("500.00");
        assertThat(returnRequest.getStoreCreditRestoredAmount()).isEqualByComparingTo("270.00");
        assertThat(order.getStoreCreditAmount()).isEqualByComparingTo("30.00");
        assertThat(publishedEvent()).isInstanceOf(ReturnAcceptedEvent.class);
    }

    @Test
    void accept_card_orderPaidByStoreCreditOnly_isRefundedAtOnce_withoutStripe() {
        paidByCardAndStoreCredit(null, "1030.00");
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 1));

        final ReturnRequestResponseDto response = inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        assertThat(response.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        assertThat(response.getRefundAmount()).isEqualByComparingTo("500.00");
        assertThat(response.getStoreCreditRestoredAmount()).isEqualByComparingTo("500.00");
        assertThat(returnRequest.getRefundedAt()).isEqualTo(returnRequest.getAcceptedAt());
        assertThat(order.getReturnedAmount()).isEqualByComparingTo("500.00");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        verify(storeCreditService, never()).creditForReturn(any());
        verify(orderRepository).save(order);
        assertThat(publishedEvent()).isInstanceOf(ReturnRefundedEvent.class);
    }

    @Test
    void accept_card_orderPaidByStoreCreditOnly_totalReturn_closesTheOrder() {
        paidByCardAndStoreCredit(null, "1030.00");
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 2), item(mouse, 1));

        inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        assertThat(returnRequest.getRefundAmount()).isEqualByComparingTo("1030.00");
        assertThat(returnRequest.getStoreCreditRestoredAmount()).isEqualByComparingTo("1030.00");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.RETURNED);
        assertThat(order.getStoreCreditAmount()).isEqualByComparingTo("0.00");
    }

    @Test
    void accept_storeCredit_orderPaidInPartByStoreCredit_restoresThatPartAndCreditsTheRest() {
        paidByCardAndStoreCredit("730.00", "300.00");
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 2), item(mouse, 1));
        returnRequest.setRefundMethod(RefundMethod.STORE_CREDIT);

        inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        // 300 back to the lots the order used (their expiry), the 730 paid by card as a new lot.
        assertThat(returnRequest.getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        assertThat(returnRequest.getStoreCreditRestoredAmount()).isEqualByComparingTo("300.00");
        verify(storeCreditService).restoreForOrder(order, new BigDecimal("300.00"));
        verify(storeCreditService).creditForReturn(returnRequest);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.RETURNED);
    }

    /** The order's 1030 paid {@code card} by card ({@code null} = no card payment) and {@code storeCredit} by store credit. */
    private void paidByCardAndStoreCredit(final String card, final String storeCredit) {
        order.getPaymentAttempts().clear();
        if (card != null) {
            order.getPaymentAttempts().add(PaymentEntityBuilder.aValidPaymentBuilder().id(1L)
                    .amount(new Money(new BigDecimal(card), CurrencyCode.EUR)).orderEntity(order).build());
        }
        order.setStoreCreditAmount(new BigDecimal(storeCredit));
        when(storeCreditService.restoreForOrder(eq(order), any(BigDecimal.class))).thenAnswer(invocation -> {
            final BigDecimal restored = invocation.<BigDecimal>getArgument(1).min(order.getStoreCreditAmount());
            order.setStoreCreditAmount(order.getStoreCreditAmount().subtract(restored));
            return restored;
        });
    }

    @ParameterizedTest
    @EnumSource(value = ReturnReason.class, names = {"WITHDRAWAL", "WRONG_ITEM"})
    void accept_resaleableReason_isRestocked(final ReturnReason reason) {
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, reason, item(laptop, 2), item(mouse, 1));

        inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        assertThat(returnRequest.getItems()).allSatisfy(line -> assertThat(line.getRestocked()).isTrue());
        verify(stockService).restock(Map.of(LAPTOP_PRODUCT, 2, MOUSE_PRODUCT, 1));
    }

    @ParameterizedTest
    @EnumSource(value = ReturnReason.class, names = {"DEFECTIVE", "DAMAGED_IN_TRANSIT"})
    void accept_damagedReason_isRefundedButNotRestocked(final ReturnReason reason) {
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, reason, item(laptop, 1));

        inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        assertThat(returnRequest.getRefundAmount()).isEqualByComparingTo("500.00");
        assertThat(returnRequest.getItems()).allSatisfy(line -> assertThat(line.getRestocked()).isFalse());
        verify(stockService, never()).restock(anyMap());
    }

    @Test
    void accept_totalReturn_refundsTheShippingAndRestoresTheRewardPoints() {
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 2), item(mouse, 1));

        inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        assertThat(returnRequest.isTotalReturn()).isTrue();
        assertThat(returnRequest.getRefundAmount()).isEqualByComparingTo("1030.00");
        assertThat(returnRequest.getRefundShippingAmount()).isEqualByComparingTo("10.00");
        verify(loyaltyService).restoreRedeemedPoints(order);
    }

    @Test
    void accept_lastReturnAfterAnAcceptedOne_isTotalAndTakesWhatIsLeft() {
        final ReturnRequestEntity earlier = aReturn(2L, ReturnStatus.ACCEPTED, ReturnReason.WITHDRAWAL, item(laptop, 1));
        earlier.setRefundAmount(new BigDecimal("500.00"));
        earlier.setRefundShippingAmount(BigDecimal.ZERO);
        final ReturnRequestEntity rejected = aReturn(3L, ReturnStatus.REFUSED_AFTER_INSPECTION, ReturnReason.DEFECTIVE, item(mouse, 1));
        returnsOfTheOrder.addAll(List.of(earlier, rejected));
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 1), item(mouse, 1));

        inspect(returnRequest, ReturnInspectionDecision.ACCEPT, null);

        // 1030 paid, 500 still owed by the earlier return (its refund is not accepted by Stripe yet).
        assertThat(returnRequest.isTotalReturn()).isTrue();
        assertThat(returnRequest.getRefundAmount()).isEqualByComparingTo("530.00");
        assertThat(returnRequest.getRefundShippingAmount()).isEqualByComparingTo("10.00");
        verify(loyaltyService).removeReturnedPoints(eq(returnRequest), eq(new BigDecimal("500.00")));
        verify(loyaltyService).restoreRedeemedPoints(order);
    }

    @Test
    void refuse_refundsAndRestocksNothing_andPublishesTheRefusal() {
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 1));

        final ReturnRequestResponseDto response = inspect(returnRequest, ReturnInspectionDecision.REFUSE, "  scratched  ");
        verifyNoInteractions(creditNoteService);

        assertThat(response.getStatus()).isEqualTo(ReturnStatus.REFUSED_AFTER_INSPECTION);
        assertThat(response.getRefusalReason()).isEqualTo("scratched");
        assertThat(response.getRefundAmount()).isNull();
        assertThat(response.getInspectedAt()).isNotNull();
        assertThat(response.getAcceptedAt()).isNull();
        assertThat(response.getItems()).allSatisfy(line -> assertThat(line.getRestocked()).isFalse());
        verifyNoInteractions(stockService, loyaltyService);
        assertThat(publishedEvent()).isInstanceOfSatisfying(ReturnRefusedEvent.class,
                event -> assertThat(event.getReturnEventDto().getRefusalReason()).isEqualTo("scratched"));
    }

    @ParameterizedTest
    @EnumSource(value = ReturnStatus.class, names = "RECEIVED", mode = EnumSource.Mode.EXCLUDE)
    void notReceived_invalidTransition(final ReturnStatus status) {
        final ReturnRequestEntity returnRequest = aReturn(1L, status, ReturnReason.WITHDRAWAL, item(laptop, 1));
        when(returnRequestRepository.findByUuid(returnRequest.getUuid())).thenReturn(Optional.of(returnRequest));

        assertThatThrownBy(() -> delegate.inspect(order.getUuid(), returnRequest.getUuid(), ReturnInspectionDecision.ACCEPT, null))
                .isInstanceOf(InvalidReturnStatusTransitionException.class);
        assertThat(returnRequest.getStatus()).isEqualTo(status);
        verify(returnRequestRepository, never()).saveAndFlush(any());
        verifyNoInteractions(stockService, loyaltyService, eventPublisher);
    }

    @Test
    void returnOfAnotherOrder_notFound() {
        final ReturnRequestEntity returnRequest = aReceivedReturn(1L, ReturnReason.WITHDRAWAL, item(laptop, 1));
        returnRequest.setOrder(OrderEntityBuilder.aValidOrderBuilder().id(999L).build());
        when(returnRequestRepository.findByUuid(returnRequest.getUuid())).thenReturn(Optional.of(returnRequest));

        assertThatThrownBy(() -> delegate.inspect(order.getUuid(), returnRequest.getUuid(), ReturnInspectionDecision.ACCEPT, null))
                .isInstanceOf(ReturnRequestNotFoundException.class);
    }

    @Test
    void orderGone_notFound() {
        final UUID unknownOrder = UUID.randomUUID();
        when(orderRepository.lockByUuid(unknownOrder)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> delegate.inspect(unknownOrder, UUID.randomUUID(), ReturnInspectionDecision.ACCEPT, null))
                .isInstanceOf(ReturnRequestNotFoundException.class);
        verify(returnRequestRepository, never()).findByUuid(any());
    }

    private ReturnRequestResponseDto inspect(final ReturnRequestEntity returnRequest, final ReturnInspectionDecision decision,
                                             final String refusalReason) {
        when(returnRequestRepository.findByUuid(returnRequest.getUuid())).thenReturn(Optional.of(returnRequest));
        returnsOfTheOrder.add(returnRequest);
        return delegate.inspect(order.getUuid(), returnRequest.getUuid(), decision, refusalReason);
    }

    private ApplicationEvent publishedEvent() {
        final ArgumentCaptor<ApplicationEvent> event = ArgumentCaptor.forClass(ApplicationEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        return event.getValue();
    }

    private ReturnRequestEntity aReceivedReturn(final Long id, final ReturnReason reason, final ReturnItemEntity... items) {
        return aReturn(id, ReturnStatus.RECEIVED, reason, items);
    }

    private ReturnRequestEntity aReturn(final Long id, final ReturnStatus status, final ReturnReason reason, final ReturnItemEntity... items) {
        final ReturnRequestEntity returnRequest = ReturnRequestEntity.builder()
                .id(id)
                .uuid(UUID.randomUUID())
                .order(order)
                .user(UserEntityBuilder.aValidUserBuilder().id(1L).build())
                .status(status)
                .reason(reason)
                .carrier(ShippingProvider.DHL)
                .returnTrackingNumber("RET-DHL-" + id)
                .items(new ArrayList<>(List.of(items)))
                .build();
        returnRequest.getItems().forEach(item -> item.setReturnRequest(returnRequest));
        return returnRequest;
    }

    private static ReturnItemEntity item(final OrderItemEntity line, final int quantity) {
        return ReturnItemEntity.builder().uuid(UUID.randomUUID()).orderItem(line).quantity(quantity).build();
    }
}
