package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.enums.RefundMethod;
import com.novatech.cybertech.dto.data.ReturnEventDto;
import com.novatech.cybertech.entities.enums.ReturnInspectionDecision;
import com.novatech.cybertech.events.ReturnApprovedEvent;
import com.novatech.cybertech.services.core.ReturnSettlementTransactionalDelegate;
import org.springframework.context.ApplicationEventPublisher;
import com.novatech.cybertech.dto.data.ReturnedQuantity;
import com.novatech.cybertech.dto.request.returns.ReturnItemRequestDto;
import com.novatech.cybertech.dto.request.returns.ReturnRequestCreateDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.OrderItemEntity;
import com.novatech.cybertech.entities.ReturnItemEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.ReturnReason;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException;
import com.novatech.cybertech.exceptions.OrderDoesntBelongsToUserException;
import com.novatech.cybertech.exceptions.OrderNotFoundException;
import com.novatech.cybertech.exceptions.OrderNotReturnableException;
import com.novatech.cybertech.exceptions.ReturnItemNotInOrderException;
import com.novatech.cybertech.exceptions.ReturnQuantityExceededException;
import com.novatech.cybertech.exceptions.ReturnRequestNotFoundException;
import com.novatech.cybertech.exceptions.ReturnWindowExpiredException;
import com.novatech.cybertech.factory.ShippingProviderStrategyFactory;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.OrderItemEntityBuilder;
import com.novatech.cybertech.fixtures.builders.ProductEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.mappers.entity.ReturnRequestMapper;
import com.novatech.cybertech.mappers.entity.ReturnRequestMapperImpl;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.services.core.ShippingProviderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static java.time.temporal.ChronoUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReturnRequestServiceImpTest {

    private static final String TRACKING = "RET-DHL-0123456789AB";
    private static final Duration WINDOW = Duration.ofDays(14);

    @Mock private ReturnRequestRepository returnRequestRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private ShippingProviderStrategyFactory shippingProviderStrategyFactory;
    @Mock private ShippingProviderService shippingProviderService;
    @Mock private ReturnSettlementTransactionalDelegate returnSettlementDelegate;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Spy private ReturnRequestMapper returnRequestMapper = new ReturnRequestMapperImpl();

    @InjectMocks
    private ReturnRequestServiceImp service;

    private UserEntity user;
    private OrderEntity order;
    private OrderItemEntity laptop;
    private OrderItemEntity mouse;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "returnWindow", WINDOW);
        user = UserEntityBuilder.aValidUserBuilder().id(1L).build();
        laptop = OrderItemEntityBuilder.aValidOrderItemBuilder().id(10L).quantity(3).unitPrice(new BigDecimal("999.00"))
                .productEntity(ProductEntityBuilder.aValidProductBuilder().uuid(UUID.randomUUID()).name("Laptop").build()).build();
        mouse = OrderItemEntityBuilder.aValidOrderItemBuilder().id(11L).quantity(1).build();
        order = OrderEntityBuilder.aValidOrderBuilder()
                .id(100L)
                .userEntity(user)
                .status(OrderStatus.DELIVERED)
                .deliveredAt(LocalDateTime.now().minusDays(2))
                .shippingProvider(ShippingProvider.DHL)
                .orderItemEntities(new ArrayList<>(List.of(laptop, mouse)))
                .build();
        when(orderRepository.lockByUuid(order.getUuid())).thenReturn(Optional.of(order));
        when(returnRequestRepository.sumReturnedQuantitiesByOrderItem(anyLong(), any())).thenReturn(List.of());
        when(returnRequestRepository.saveAndFlush(any(ReturnRequestEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(shippingProviderStrategyFactory.getStrategy(ShippingProvider.DHL)).thenReturn(shippingProviderService);
        when(shippingProviderService.createReturnTrackingNumber()).thenReturn(TRACKING);
    }

    @Nested
    @DisplayName("requestReturn")
    class RequestReturn {

        @Test
        @DisplayName("WITHDRAWAL: APPROVED at once, tracking of the order's carrier, lines and labels in the response")
        void withdrawalIsApprovedAtOnce() {
            final ReturnRequestResponseDto response = service.requestReturn(user.getKeycloakId(),
                    request(ReturnReason.WITHDRAWAL, "  changed my mind  ", item(laptop, 2)));

            assertThat(response.getStatus()).isEqualTo(ReturnStatus.APPROVED);
            assertThat(response.getStatusLabel()).isEqualTo(ReturnStatus.APPROVED.getLabel());
            assertThat(response.getReason()).isEqualTo(ReturnReason.WITHDRAWAL);
            assertThat(response.getReasonLabel()).isEqualTo("Droit de rétractation");
            assertThat(response.getTrackingNumber()).isEqualTo(TRACKING);
            assertThat(response.getCarrier()).isEqualTo(ShippingProvider.DHL);
            assertThat(response.getOrderUuid()).isEqualTo(order.getUuid());
            assertThat(response.getComment()).isEqualTo("changed my mind");
            assertThat(response.getRequestedAt()).isCloseTo(LocalDateTime.now(), within(5, SECONDS));
            assertThat(response.getApprovedAt()).isEqualTo(response.getRequestedAt());
            assertThat(response.getRejectedAt()).isNull();
            assertThat(response.getItems()).singleElement().satisfies(line -> {
                assertThat(line.getOrderItemUuid()).isEqualTo(laptop.getUuid());
                assertThat(line.getProductUuid()).isEqualTo(laptop.getProductEntity().getUuid());
                assertThat(line.getProductName()).isEqualTo("Laptop");
                assertThat(line.getQuantity()).isEqualTo(2);
                assertThat(line.getUnitPrice()).isEqualByComparingTo("999.00");
            });

            final ReturnRequestEntity saved = captureSaved();
            assertThat(saved.getOrder()).isSameAs(order);
            assertThat(saved.getUser()).isSameAs(user);
            assertThat(saved.getItems()).singleElement().satisfies(line -> assertThat(line.getReturnRequest()).isSameAs(saved));
        }

        @ParameterizedTest
        @EnumSource(value = ReturnReason.class, names = "WITHDRAWAL", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("other reasons stay REQUESTED, without tracking number")
        void otherReasonsWaitForAnAdmin(final ReturnReason reason) {
            final ReturnRequestResponseDto response = service.requestReturn(user.getKeycloakId(), request(reason, null, item(mouse, 1)));

            assertThat(response.getStatus()).isEqualTo(ReturnStatus.REQUESTED);
            assertThat(response.getTrackingNumber()).isNull();
            assertThat(response.getApprovedAt()).isNull();
            assertThat(response.getCarrier()).isEqualTo(ShippingProvider.DHL);
            verifyNoInteractions(shippingProviderStrategyFactory);
        }

        @Test
        @DisplayName("the carrier is the order's (FEDEX)")
        void carrierIsTheOrders() {
            order.setShippingProvider(ShippingProvider.FEDEX);
            final ShippingProviderService fedex = org.mockito.Mockito.mock(ShippingProviderService.class);
            when(shippingProviderStrategyFactory.getStrategy(ShippingProvider.FEDEX)).thenReturn(fedex);
            when(fedex.createReturnTrackingNumber()).thenReturn("RET-FEDEX-X");

            final ReturnRequestResponseDto response = service.requestReturn(user.getKeycloakId(), request(ReturnReason.WITHDRAWAL, null, item(mouse, 1)));

            assertThat(response.getCarrier()).isEqualTo(ShippingProvider.FEDEX);
            assertThat(response.getTrackingNumber()).isEqualTo("RET-FEDEX-X");
        }

        @Test
        @DisplayName("blank comment is stored as null")
        void blankCommentIsNull() {
            service.requestReturn(user.getKeycloakId(), request(ReturnReason.DEFECTIVE, "   ", item(mouse, 1)));

            assertThat(captureSaved().getComment()).isNull();
        }

        @Test
        @DisplayName("refund method: CARD when absent, STORE_CREDIT when chosen")
        void refundMethod() {
            service.requestReturn(user.getKeycloakId(), request(ReturnReason.DEFECTIVE, null, item(mouse, 1)));
            assertThat(captureSaved().getRefundMethod()).isEqualTo(RefundMethod.CARD);
        }

        @Test
        @DisplayName("refund method STORE_CREDIT is kept and returned")
        void storeCreditIsKept() {
            final ReturnRequestResponseDto response = service.requestReturn(user.getKeycloakId(),
                    request(ReturnReason.WITHDRAWAL, null, item(mouse, 1)).toBuilder().refundMethod(RefundMethod.STORE_CREDIT).build());

            assertThat(captureSaved().getRefundMethod()).isEqualTo(RefundMethod.STORE_CREDIT);
            assertThat(response.getRefundMethod()).isEqualTo(RefundMethod.STORE_CREDIT);
        }

        @Test
        @DisplayName("the same line twice is summed into one return line")
        void duplicateLinesAreSummed() {
            service.requestReturn(user.getKeycloakId(), request(ReturnReason.DEFECTIVE, null, item(laptop, 1), item(mouse, 1), item(laptop, 2)));

            final List<ReturnItemEntity> lines = captureSaved().getItems();
            assertThat(lines).hasSize(2);
            assertThat(lines.getFirst().getOrderItem()).isSameAs(laptop);
            assertThat(lines.getFirst().getQuantity()).isEqualTo(3);
            assertThat(lines.get(1).getOrderItem()).isSameAs(mouse);
        }

        @Test
        @DisplayName("the order row is locked (SELECT ... FOR UPDATE), never read unlocked")
        void locksTheOrderRow() {
            service.requestReturn(user.getKeycloakId(), request(ReturnReason.DEFECTIVE, null, item(mouse, 1)));

            verify(orderRepository).lockByUuid(order.getUuid());
            verify(orderRepository, never()).findByUuid(any());
        }

        @Test
        @DisplayName("unknown order -> ORDER_NOT_FOUND")
        void unknownOrder() {
            final UUID unknown = UUID.randomUUID();
            when(orderRepository.lockByUuid(unknown)).thenReturn(Optional.empty());
            final ReturnRequestCreateDto request = request(ReturnReason.DEFECTIVE, null, item(mouse, 1));
            request.setOrderUuid(unknown);

            assertThatThrownBy(() -> service.requestReturn(user.getKeycloakId(), request)).isInstanceOf(OrderNotFoundException.class);
            verify(returnRequestRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("order of another user -> ORDER_DOESNT_BELONGS_TO_USER, nothing read nor saved")
        void orderOfAnotherUser() {
            assertThatThrownBy(() -> service.requestReturn("someone-else", request(ReturnReason.WITHDRAWAL, null, item(mouse, 1))))
                    .isInstanceOf(OrderDoesntBelongsToUserException.class);
            verify(returnRequestRepository, never()).sumReturnedQuantitiesByOrderItem(anyLong(), any());
            verify(returnRequestRepository, never()).saveAndFlush(any());
        }

        @ParameterizedTest
        @EnumSource(value = OrderStatus.class, names = "DELIVERED", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("order not DELIVERED -> ORDER_NOT_RETURNABLE")
        void orderNotDelivered(final OrderStatus status) {
            order.setStatus(status);

            assertThatThrownBy(() -> service.requestReturn(user.getKeycloakId(), request(ReturnReason.WITHDRAWAL, null, item(mouse, 1))))
                    .isInstanceOf(OrderNotReturnableException.class)
                    .hasMessageContaining(status.name());
        }

        @Test
        @DisplayName("window: one minute before its end is accepted")
        void windowLastMinuteAccepted() {
            order.setDeliveredAt(LocalDateTime.now().minus(WINDOW).plusMinutes(1));

            assertThat(service.requestReturn(user.getKeycloakId(), request(ReturnReason.WITHDRAWAL, null, item(mouse, 1))).getStatus())
                    .isEqualTo(ReturnStatus.APPROVED);
        }

        @Test
        @DisplayName("window: one minute after its end -> RETURN_WINDOW_EXPIRED")
        void windowOver() {
            order.setDeliveredAt(LocalDateTime.now().minus(WINDOW).minusMinutes(1));

            assertThatThrownBy(() -> service.requestReturn(user.getKeycloakId(), request(ReturnReason.WITHDRAWAL, null, item(mouse, 1))))
                    .isInstanceOf(ReturnWindowExpiredException.class)
                    .hasMessageContaining("14 days");
            verify(returnRequestRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("window comes from cybertech.returns.window")
        void windowIsConfigurable() {
            ReflectionTestUtils.setField(service, "returnWindow", Duration.ofDays(30));
            order.setDeliveredAt(LocalDateTime.now().minusDays(20));

            assertThat(service.requestReturn(user.getKeycloakId(), request(ReturnReason.DEFECTIVE, null, item(mouse, 1))).getStatus())
                    .isEqualTo(ReturnStatus.REQUESTED);
        }

        @Test
        @DisplayName("delivered order without delivery date (legacy row) -> RETURN_WINDOW_EXPIRED")
        void noDeliveryDate() {
            order.setDeliveredAt(null);

            assertThatThrownBy(() -> service.requestReturn(user.getKeycloakId(), request(ReturnReason.WITHDRAWAL, null, item(mouse, 1))))
                    .isInstanceOf(ReturnWindowExpiredException.class);
        }

        @Test
        @DisplayName("a line of another order -> RETURN_ITEM_NOT_IN_ORDER")
        void lineOfAnotherOrder() {
            final UUID foreignLine = UUID.randomUUID();
            final ReturnRequestCreateDto request = request(ReturnReason.DEFECTIVE, null, item(mouse, 1),
                    ReturnItemRequestDto.builder().orderItemUuid(foreignLine).quantity(1).build());

            assertThatThrownBy(() -> service.requestReturn(user.getKeycloakId(), request))
                    .isInstanceOf(ReturnItemNotInOrderException.class)
                    .hasMessageContaining(foreignLine.toString());
            verify(returnRequestRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("the whole ordered quantity can be returned")
        void wholeQuantity() {
            assertThat(service.requestReturn(user.getKeycloakId(), request(ReturnReason.DEFECTIVE, null, item(laptop, 3))).getItems())
                    .singleElement().satisfies(line -> assertThat(line.getQuantity()).isEqualTo(3));
        }

        @Test
        @DisplayName("more than ordered -> RETURN_QUANTITY_EXCEEDED")
        void moreThanOrdered() {
            assertThatThrownBy(() -> service.requestReturn(user.getKeycloakId(), request(ReturnReason.DEFECTIVE, null, item(laptop, 4))))
                    .isInstanceOf(ReturnQuantityExceededException.class)
                    .hasMessageContaining("3 left");
        }

        @Test
        @DisplayName("summed duplicates beyond the ordered quantity -> RETURN_QUANTITY_EXCEEDED")
        void summedDuplicatesExceed() {
            assertThatThrownBy(() -> service.requestReturn(user.getKeycloakId(), request(ReturnReason.DEFECTIVE, null, item(laptop, 2), item(laptop, 2))))
                    .isInstanceOf(ReturnQuantityExceededException.class);
        }

        @Test
        @DisplayName("units already in the order's other non-rejected returns are deducted; REJECTED returns are excluded from the sum")
        void previousReturnsAreDeducted() {
            when(returnRequestRepository.sumReturnedQuantitiesByOrderItem(eq(100L), any()))
                    .thenReturn(List.of(new ReturnedQuantity(10L, 2L), new ReturnedQuantity(11L, 1L)));

            // 3 ordered - 2 already returned = 1 left on the laptop line.
            assertThat(service.requestReturn(user.getKeycloakId(), request(ReturnReason.DEFECTIVE, null, item(laptop, 1))).getItems())
                    .singleElement().satisfies(line -> assertThat(line.getQuantity()).isEqualTo(1));
            verify(returnRequestRepository).sumReturnedQuantitiesByOrderItem(100L, Set.of(ReturnStatus.REJECTED));

            assertThatThrownBy(() -> service.requestReturn(user.getKeycloakId(), request(ReturnReason.DEFECTIVE, null, item(laptop, 2))))
                    .isInstanceOf(ReturnQuantityExceededException.class)
                    .hasMessageContaining("1 left");
            assertThatThrownBy(() -> service.requestReturn(user.getKeycloakId(), request(ReturnReason.DEFECTIVE, null, item(mouse, 1))))
                    .isInstanceOf(ReturnQuantityExceededException.class)
                    .hasMessageContaining("0 left");
        }
    }

    @Nested
    @DisplayName("customer reads")
    class CustomerReads {

        @Test
        void findMine_mapsThePage() {
            final Pageable pageable = PageRequest.of(0, 20);
            when(returnRequestRepository.findByUser_KeycloakId(user.getKeycloakId(), pageable))
                    .thenReturn(new PageImpl<>(List.of(aReturn(ReturnStatus.REQUESTED))));

            final Page<ReturnRequestResponseDto> page = service.findMine(user.getKeycloakId(), pageable);

            assertThat(page.getContent()).singleElement().satisfies(dto -> {
                assertThat(dto.getStatus()).isEqualTo(ReturnStatus.REQUESTED);
                assertThat(dto.getOrderUuid()).isEqualTo(order.getUuid());
            });
        }

        @Test
        void getMine_found() {
            final ReturnRequestEntity mine = aReturn(ReturnStatus.APPROVED);
            when(returnRequestRepository.findByUuidAndUser_KeycloakId(mine.getUuid(), user.getKeycloakId())).thenReturn(Optional.of(mine));

            assertThat(service.getMine(user.getKeycloakId(), mine.getUuid()).getUuid()).isEqualTo(mine.getUuid());
        }

        @Test
        void getMine_unknownOrAnotherUsers_returnRequestNotFound() {
            final UUID uuid = UUID.randomUUID();
            when(returnRequestRepository.findByUuidAndUser_KeycloakId(uuid, user.getKeycloakId())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getMine(user.getKeycloakId(), uuid))
                    .isInstanceOf(ReturnRequestNotFoundException.class)
                    .hasMessageContaining(uuid.toString());
        }

        @Test
        void getForAdmin_anyReturn() {
            final ReturnRequestEntity any = aReturn(ReturnStatus.ACCEPTED);
            when(returnRequestRepository.findByUuid(any.getUuid())).thenReturn(Optional.of(any));

            assertThat(service.getForAdmin(any.getUuid()).getUuid()).isEqualTo(any.getUuid());
        }

        @Test
        void getForAdmin_unknown_returnRequestNotFound() {
            final UUID uuid = UUID.randomUUID();
            when(returnRequestRepository.findByUuid(uuid)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getForAdmin(uuid)).isInstanceOf(ReturnRequestNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("admin")
    class Admin {

        @Test
        void findAll_withoutFilter_passesNull() {
            final Pageable pageable = PageRequest.of(0, 20);
            when(returnRequestRepository.findAllByOptionalStatuses(null, pageable)).thenReturn(new PageImpl<>(List.of(aReturn(ReturnStatus.REQUESTED))));

            assertThat(service.findAll(null, pageable).getContent()).hasSize(1);
            assertThat(service.findAll(Set.of(), pageable).getContent()).hasSize(1);
        }

        @Test
        void findAll_withFilter_passesIt() {
            final Pageable pageable = PageRequest.of(0, 20);
            final Set<ReturnStatus> statuses = Set.of(ReturnStatus.REQUESTED, ReturnStatus.APPROVED);
            when(returnRequestRepository.findAllByOptionalStatuses(statuses, pageable)).thenReturn(Page.empty());

            assertThat(service.findAll(statuses, pageable).getContent()).isEmpty();
            verify(returnRequestRepository).findAllByOptionalStatuses(statuses, pageable);
        }

        @Test
        void approve_requested_becomesApprovedWithTracking() {
            final ReturnRequestEntity requested = aReturn(ReturnStatus.REQUESTED);
            when(returnRequestRepository.findByUuid(requested.getUuid())).thenReturn(Optional.of(requested));

            final ReturnRequestResponseDto response = service.approve(requested.getUuid());

            assertThat(response.getStatus()).isEqualTo(ReturnStatus.APPROVED);
            assertThat(response.getTrackingNumber()).isEqualTo(TRACKING);
            assertThat(response.getApprovedAt()).isCloseTo(LocalDateTime.now(), within(5, SECONDS));
            verify(returnRequestRepository).saveAndFlush(requested);
        }

        @Test
        void reject_requested_becomesRejectedWithTheReason() {
            final ReturnRequestEntity requested = aReturn(ReturnStatus.REQUESTED);
            when(returnRequestRepository.findByUuid(requested.getUuid())).thenReturn(Optional.of(requested));

            final ReturnRequestResponseDto response = service.reject(requested.getUuid(), "  used product  ");

            assertThat(response.getStatus()).isEqualTo(ReturnStatus.REJECTED);
            assertThat(response.getRejectionReason()).isEqualTo("used product");
            assertThat(response.getRejectedAt()).isCloseTo(LocalDateTime.now(), within(5, SECONDS));
            assertThat(response.getTrackingNumber()).isNull();
            verifyNoInteractions(shippingProviderStrategyFactory);
        }

        @Test
        void approveOrReject_unknown_returnRequestNotFound() {
            final UUID uuid = UUID.randomUUID();
            when(returnRequestRepository.findByUuid(uuid)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.approve(uuid)).isInstanceOf(ReturnRequestNotFoundException.class);
            assertThatThrownBy(() -> service.reject(uuid, "no")).isInstanceOf(ReturnRequestNotFoundException.class);
        }

        @ParameterizedTest
        @EnumSource(value = ReturnStatus.class, names = "REQUESTED", mode = EnumSource.Mode.EXCLUDE)
        void approve_notRequested_invalidTransition(final ReturnStatus status) {
            final ReturnRequestEntity other = aReturn(status);
            when(returnRequestRepository.findByUuid(other.getUuid())).thenReturn(Optional.of(other));

            assertThatThrownBy(() -> service.approve(other.getUuid()))
                    .isInstanceOf(InvalidReturnStatusTransitionException.class)
                    .hasMessageContaining(status.name());
            assertThat(other.getStatus()).isEqualTo(status);
            verify(returnRequestRepository, never()).saveAndFlush(any());
        }

        @ParameterizedTest
        @EnumSource(value = ReturnStatus.class, names = "REQUESTED", mode = EnumSource.Mode.EXCLUDE)
        void reject_notRequested_invalidTransition(final ReturnStatus status) {
            final ReturnRequestEntity other = aReturn(status);
            when(returnRequestRepository.findByUuid(other.getUuid())).thenReturn(Optional.of(other));

            assertThatThrownBy(() -> service.reject(other.getUuid(), "no"))
                    .isInstanceOf(InvalidReturnStatusTransitionException.class);
            assertThat(other.getStatus()).isEqualTo(status);
            verify(returnRequestRepository, never()).saveAndFlush(any());
        }
    }

    @Nested
    @DisplayName("Approval events and inspection")
    class EventsAndInspection {

        @Test
        void withdrawal_publishesReturnApprovedWithTrackingAndCarrier() {
            service.requestReturn(user.getKeycloakId(), request(ReturnReason.WITHDRAWAL, null, item(laptop, 1)));

            final ArgumentCaptor<ReturnApprovedEvent> event = ArgumentCaptor.forClass(ReturnApprovedEvent.class);
            verify(eventPublisher).publishEvent(event.capture());
            final ReturnEventDto dto = event.getValue().getReturnEventDto();
            assertThat(dto.getTrackingNumber()).isEqualTo(TRACKING);
            assertThat(dto.getCarrier()).isEqualTo(ShippingProvider.DHL);
            assertThat(dto.getOrderUuid()).isEqualTo(order.getUuid());
            assertThat(dto.getUserContactDto().getEmail()).isEqualTo(user.getEmail());
        }

        @Test
        void requestedReturn_publishesNothing() {
            service.requestReturn(user.getKeycloakId(), request(ReturnReason.DEFECTIVE, null, item(mouse, 1)));

            verifyNoInteractions(eventPublisher);
        }

        @Test
        void adminApproval_publishesReturnApproved() {
            final ReturnRequestEntity requested = aReturn(ReturnStatus.REQUESTED);
            when(returnRequestRepository.findByUuid(requested.getUuid())).thenReturn(Optional.of(requested));

            service.approve(requested.getUuid());

            final ArgumentCaptor<ReturnApprovedEvent> event = ArgumentCaptor.forClass(ReturnApprovedEvent.class);
            verify(eventPublisher).publishEvent(event.capture());
            assertThat(event.getValue().getReturnEventDto().getReturnUuid()).isEqualTo(requested.getUuid());
            assertThat(event.getValue().getReturnEventDto().getTrackingNumber()).isEqualTo(TRACKING);
        }

        @Test
        void rejection_publishesNothing() {
            final ReturnRequestEntity requested = aReturn(ReturnStatus.REQUESTED);
            when(returnRequestRepository.findByUuid(requested.getUuid())).thenReturn(Optional.of(requested));

            service.reject(requested.getUuid(), "no");

            verifyNoInteractions(eventPublisher);
        }

        @Test
        void inspect_delegatesWithTheOrderOfTheReturn() {
            final UUID returnUuid = UUID.randomUUID();
            final ReturnRequestResponseDto settled = ReturnRequestResponseDto.builder().uuid(returnUuid).status(ReturnStatus.ACCEPTED).build();
            when(returnRequestRepository.findOrderUuidByUuid(returnUuid)).thenReturn(Optional.of(order.getUuid()));
            when(returnSettlementDelegate.inspect(order.getUuid(), returnUuid, ReturnInspectionDecision.REFUSE, "used")).thenReturn(settled);

            assertThat(service.inspect(returnUuid, ReturnInspectionDecision.REFUSE, "used")).isSameAs(settled);
        }

        @Test
        void inspect_unknownReturn_returnRequestNotFound() {
            final UUID returnUuid = UUID.randomUUID();
            when(returnRequestRepository.findOrderUuidByUuid(returnUuid)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.inspect(returnUuid, ReturnInspectionDecision.ACCEPT, null))
                    .isInstanceOf(ReturnRequestNotFoundException.class);
            verifyNoInteractions(returnSettlementDelegate);
        }
    }

    private ReturnRequestEntity captureSaved() {
        final ArgumentCaptor<ReturnRequestEntity> captor = ArgumentCaptor.forClass(ReturnRequestEntity.class);
        verify(returnRequestRepository).saveAndFlush(captor.capture());
        return captor.getValue();
    }

    private ReturnRequestEntity aReturn(final ReturnStatus status) {
        final ReturnRequestEntity entity = ReturnRequestEntity.builder()
                .uuid(UUID.randomUUID())
                .order(order)
                .user(user)
                .status(status)
                .reason(ReturnReason.DEFECTIVE)
                .carrier(ShippingProvider.DHL)
                .requestedAt(LocalDateTime.now().minusHours(1))
                .build();
        entity.getItems().add(ReturnItemEntity.builder().returnRequest(entity).orderItem(mouse).quantity(1).build());
        return entity;
    }

    private ReturnRequestCreateDto request(final ReturnReason reason, final String comment, final ReturnItemRequestDto... items) {
        return ReturnRequestCreateDto.builder().orderUuid(order.getUuid()).reason(reason).comment(comment).items(List.of(items)).build();
    }

    private static ReturnItemRequestDto item(final OrderItemEntity line, final int quantity) {
        return ReturnItemRequestDto.builder().orderItemUuid(line.getUuid()).quantity(quantity).build();
    }
}
