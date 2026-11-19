package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.events.OrderDeliveredEvent;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import org.junit.jupiter.api.DisplayName;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.services.core.LoyaltyService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeliverOrderTransactionalDelegateTest {

    private static final LocalDateTime SHIPPED_BEFORE = LocalDateTime.of(2026, 11, 16, 12, 0);

    @Mock private OrderRepository orderRepository;
    @Mock private LoyaltyService loyaltyService;
    @Mock private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private DeliverOrderTransactionalDelegate delegate;

    private OrderEntity shipped(final LocalDateTime shippedAt) {
        return OrderEntityBuilder.aValidOrderBuilder().id(3L).status(OrderStatus.SHIPPED).shippedAt(shippedAt)
                .userEntity(UserEntityBuilder.aValidUserBuilder().firstName("Ada").keycloakId("kc-ada").build()).build();
    }

    @Test
    void deliversAndCreditsThePoints() {
        final OrderEntity order = shipped(SHIPPED_BEFORE.minusMinutes(5));
        when(orderRepository.findById(3L)).thenReturn(Optional.of(order));

        assertThat(delegate.deliver(3L, SHIPPED_BEFORE)).isTrue();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(order.getDeliveredAt()).isNotNull();
        verify(orderRepository).saveAndFlush(order);
        verify(loyaltyService).creditDeliveredOrder(order);
    }

    @Test
    @DisplayName("publishes OrderDeliveredEvent with the points made available, for the e-mail/SMS and push after commit")
    void publishesTheDeliveredEventWithThePoints() {
        final OrderEntity order = shipped(SHIPPED_BEFORE.minusMinutes(5));
        when(orderRepository.findById(3L)).thenReturn(Optional.of(order));
        when(loyaltyService.creditDeliveredOrder(order)).thenReturn(249);

        delegate.deliver(3L, SHIPPED_BEFORE);

        final ArgumentCaptor<OrderDeliveredEvent> event = ArgumentCaptor.forClass(OrderDeliveredEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().getLoyaltyPoints()).isEqualTo(249);
        assertThat(event.getValue().getOrderEventDto().getOrderUuid()).isEqualTo(order.getUuid());
        assertThat(event.getValue().getOrderEventDto().getOrderStatus()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(event.getValue().getOrderEventDto().getUserContactDto().getName()).isEqualTo("Ada");
        assertThat(event.getValue().getOrderEventDto().getUserContactDto().getKeycloakId()).isEqualTo("kc-ada");
    }

    @Test
    void legacyOrderWithoutShippedAtIsDelivered() {
        final OrderEntity order = shipped(null);
        when(orderRepository.findById(3L)).thenReturn(Optional.of(order));

        assertThat(delegate.deliver(3L, SHIPPED_BEFORE)).isTrue();
    }

    @Test
    void shippedTooRecentlyIsSkipped() {
        final OrderEntity order = shipped(SHIPPED_BEFORE.plusSeconds(1));
        when(orderRepository.findById(3L)).thenReturn(Optional.of(order));

        assertThat(delegate.deliver(3L, SHIPPED_BEFORE)).isFalse();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.SHIPPED);
        verifyNoInteractions(loyaltyService, eventPublisher);
    }

    @Test
    void notShippedAnymoreIsSkipped() {
        final OrderEntity order = OrderEntityBuilder.aValidOrderBuilder().status(OrderStatus.DELIVERED).build();
        when(orderRepository.findById(3L)).thenReturn(Optional.of(order));

        assertThat(delegate.deliver(3L, SHIPPED_BEFORE)).isFalse();
        verify(orderRepository, never()).saveAndFlush(order);
        verifyNoInteractions(loyaltyService);
    }

    @Test
    void missingOrderIsSkipped() {
        when(orderRepository.findById(3L)).thenReturn(Optional.empty());
        assertThat(delegate.deliver(3L, SHIPPED_BEFORE)).isFalse();
    }
}
