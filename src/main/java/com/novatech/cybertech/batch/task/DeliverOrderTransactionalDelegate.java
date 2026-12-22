package com.novatech.cybertech.batch.task;

import org.springframework.context.ApplicationEventPublisher;
import com.novatech.cybertech.events.OrderDeliveredEvent;
import com.novatech.cybertech.dto.data.OrderEventDto;
import com.novatech.cybertech.utils.UserContactUtils;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.services.core.LoyaltyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Marks one shipped order delivered and credits its loyalty points, in its own transaction (same
 * reason as {@link ShipOrderTransactionalDelegate}: the tasklet runs inside the step's chunk
 * transaction, and a failure or a concurrent change must only skip this order).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeliverOrderTransactionalDelegate {

    private final OrderRepository orderRepository;
    private final LoyaltyService loyaltyService;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * {@code SHIPPED} → {@code DELIVERED} with {@code deliveredAt}, then the points credit, both
     * committed together: the points are available exactly when the order is delivered.
     *
     * @param orderId       id of the order to deliver
     * @param shippedBefore end of the delivery delay: an order shipped later is skipped
     * @return {@code true} when the order was delivered by this call
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean deliver(final Long orderId, final LocalDateTime shippedBefore) {
        final OrderEntity order = orderRepository.findById(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.SHIPPED) {
            return false;
        }
        if (order.getShippedAt() != null && order.getShippedAt().isAfter(shippedBefore)) {
            return false;
        }
        order.setStatus(OrderStatus.DELIVERED);
        order.setDeliveredAt(LocalDateTime.now());
        orderRepository.saveAndFlush(order);
        final int points = loyaltyService.creditDeliveredOrder(order);
        log.info("Order {} delivered, {} loyalty point(s) available", order.getUuid(), points);
        // E-mail/SMS and Web Push go out after commit (NotificationListener, WebPushNotificationListener).
        eventPublisher.publishEvent(new OrderDeliveredEvent(OrderEventDto.builder()
                .orderUuid(order.getUuid())
                .orderStatus(order.getStatus())
                .shippingType(order.getShippingType())
                .shippingProvider(order.getShippingProvider())
                .userContactDto(UserContactUtils.toUserContact(order.getUserEntity()))
                .build(), points));
        return true;
    }
}
