package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.enums.RefundMethod;
import com.novatech.cybertech.dto.data.ReturnedQuantity;
import com.novatech.cybertech.dto.request.returns.ReturnItemRequestDto;
import com.novatech.cybertech.dto.request.returns.ReturnRequestCreateDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.BaseEntity;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.OrderItemEntity;
import com.novatech.cybertech.entities.ReturnItemEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.entities.enums.ReturnReason;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException;
import com.novatech.cybertech.exceptions.OrderDoesntBelongsToUserException;
import com.novatech.cybertech.exceptions.OrderNotFoundException;
import com.novatech.cybertech.exceptions.OrderNotReturnableException;
import com.novatech.cybertech.exceptions.ReturnItemNotInOrderException;
import com.novatech.cybertech.exceptions.ReturnQuantityExceededException;
import com.novatech.cybertech.exceptions.ReturnRequestNotFoundException;
import com.novatech.cybertech.exceptions.ReturnWindowExpiredException;
import com.novatech.cybertech.factory.ShippingProviderStrategyFactory;
import com.novatech.cybertech.mappers.entity.ReturnRequestMapper;
import com.novatech.cybertech.repositories.OrderRepository;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import com.novatech.cybertech.services.core.ReturnRequestService;
import com.novatech.cybertech.services.core.ReturnSettlementTransactionalDelegate;
import com.novatech.cybertech.utils.ReturnEventUtils;
import com.novatech.cybertech.events.ReturnApprovedEvent;
import com.novatech.cybertech.entities.enums.ReturnInspectionDecision;
import org.springframework.context.ApplicationEventPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** See {@link ReturnRequestService}. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReturnRequestServiceImp implements ReturnRequestService {

    /** Statuses whose units are free to be returned again. */
    private static final Set<ReturnStatus> NOT_COUNTED_STATUSES = Set.of(ReturnStatus.REJECTED);
    private static final String ORDER_PREFIX = "Order ";
    private static final String RETURN_PREFIX = "Return request ";

    private final ReturnRequestRepository returnRequestRepository;
    private final OrderRepository orderRepository;
    private final ReturnRequestMapper returnRequestMapper;
    private final ShippingProviderStrategyFactory shippingProviderStrategyFactory;
    private final ReturnSettlementTransactionalDelegate returnSettlementDelegate;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${cybertech.returns.window:14d}")
    private Duration returnWindow;

    /**
     * The order row is locked ({@code SELECT ... FOR UPDATE}) by the very first statement of the
     * transaction: a concurrent request for the same order waits here until this one commits.
     * Being first matters on MySQL (REPEATABLE READ): the snapshot of the plain reads below
     * (lines, quantities already returned) is only taken once the lock is held, so the second
     * request sees the first one's return and cannot over-return.
     */
    @Override
    @Transactional
    public ReturnRequestResponseDto requestReturn(final String keycloakId, final ReturnRequestCreateDto request) {
        final OrderEntity order = orderRepository.lockByUuid(request.getOrderUuid())
                .orElseThrow(() -> new OrderNotFoundException(ORDER_PREFIX + request.getOrderUuid() + " not found"));
        if (!OrderManagementServiceImp.isCurrentUserOrderInitiator(order, keycloakId)) {
            throw new OrderDoesntBelongsToUserException(ORDER_PREFIX + order.getUuid() + " does not belong to the current user");
        }
        if (order.getStatus() != OrderStatus.DELIVERED) {
            throw new OrderNotReturnableException(ORDER_PREFIX + order.getUuid() + " is " + order.getStatus() + ": only a delivered order can be returned");
        }
        final LocalDateTime now = LocalDateTime.now();
        // A delivered order without delivery date (delivered before the column existed) is old: window over.
        if (order.getDeliveredAt() == null || now.isAfter(order.getDeliveredAt().plus(returnWindow))) {
            throw new ReturnWindowExpiredException("The return window of order " + order.getUuid() + " (" + returnWindow.toDays() + " days after delivery) is over");
        }

        final Map<UUID, Integer> requestedByLine = request.getItems().stream()
                .collect(Collectors.groupingBy(ReturnItemRequestDto::getOrderItemUuid, LinkedHashMap::new,
                        Collectors.summingInt(ReturnItemRequestDto::getQuantity)));
        final Map<UUID, OrderItemEntity> lines = order.getOrderItemEntities().stream()
                .collect(Collectors.toMap(BaseEntity::getUuid, Function.identity()));
        final List<UUID> unknownLines = requestedByLine.keySet().stream().filter(uuid -> !lines.containsKey(uuid)).toList();
        if (!unknownLines.isEmpty()) {
            throw new ReturnItemNotInOrderException("Order item(s) " + unknownLines + " are not part of order " + order.getUuid());
        }

        final Map<Long, Long> alreadyReturned = returnRequestRepository
                .sumReturnedQuantitiesByOrderItem(order.getId(), NOT_COUNTED_STATUSES).stream()
                .collect(Collectors.toMap(ReturnedQuantity::orderItemId, ReturnedQuantity::quantity));
        requestedByLine.forEach((lineUuid, quantity) -> {
            final OrderItemEntity line = lines.get(lineUuid);
            final long left = line.getQuantity() - alreadyReturned.getOrDefault(line.getId(), 0L);
            if (quantity > left) {
                throw new ReturnQuantityExceededException("Order item " + lineUuid + ": " + quantity
                        + " unit(s) requested, " + Math.max(left, 0L) + " left to return");
            }
        });

        final ReturnRequestEntity returnRequest = ReturnRequestEntity.builder()
                .order(order)
                .user(order.getUserEntity())
                .status(ReturnStatus.REQUESTED)
                .reason(request.getReason())
                .comment(request.getComment() == null || request.getComment().isBlank() ? null : request.getComment().strip())
                .carrier(order.getShippingProvider())
                .requestedAt(now)
                .refundMethod(request.getRefundMethod() != null ? request.getRefundMethod() : RefundMethod.CARD)
                .build();
        requestedByLine.forEach((lineUuid, quantity) -> returnRequest.getItems().add(ReturnItemEntity.builder()
                .returnRequest(returnRequest)
                .orderItem(lines.get(lineUuid))
                .quantity(quantity)
                .build()));
        // The legal withdrawal right needs no decision: label issued at once.
        if (request.getReason() == ReturnReason.WITHDRAWAL) {
            markApproved(returnRequest, now);
        }

        final ReturnRequestEntity saved = returnRequestRepository.saveAndFlush(returnRequest);
        log.info("Return {} {} for order {} ({}, {} line(s))", saved.getUuid(), saved.getStatus(), order.getUuid(),
                saved.getReason(), saved.getItems().size());
        if (saved.getStatus() == ReturnStatus.APPROVED) {
            eventPublisher.publishEvent(new ReturnApprovedEvent(ReturnEventUtils.toEventDto(saved)));
        }
        return returnRequestMapper.toResponseDto(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ReturnRequestResponseDto> findMine(final String keycloakId, final Pageable pageable) {
        return returnRequestRepository.findByUser_KeycloakId(keycloakId, pageable).map(returnRequestMapper::toResponseDto);
    }

    @Override
    @Transactional(readOnly = true)
    public ReturnRequestResponseDto getMine(final String keycloakId, final UUID returnUuid) {
        return returnRequestRepository.findByUuidAndUser_KeycloakId(returnUuid, keycloakId)
                .map(returnRequestMapper::toResponseDto)
                .orElseThrow(() -> notFound(returnUuid));
    }

    @Override
    @Transactional(readOnly = true)
    public ReturnRequestResponseDto getForAdmin(final UUID returnUuid) {
        return returnRequestRepository.findByUuid(returnUuid)
                .map(returnRequestMapper::toResponseDto)
                .orElseThrow(() -> notFound(returnUuid));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ReturnRequestResponseDto> findAll(final Set<ReturnStatus> statuses, final Pageable pageable) {
        final Set<ReturnStatus> filter = statuses == null || statuses.isEmpty() ? null : statuses;
        return returnRequestRepository.findAllByOptionalStatuses(filter, pageable).map(returnRequestMapper::toResponseDto);
    }

    @Override
    @Transactional
    public ReturnRequestResponseDto approve(final UUID returnUuid) {
        final ReturnRequestEntity returnRequest = findRequested(returnUuid, ReturnStatus.APPROVED);
        markApproved(returnRequest, LocalDateTime.now());
        final ReturnRequestEntity saved = returnRequestRepository.saveAndFlush(returnRequest);
        log.info("Return {} approved, tracking {}", saved.getUuid(), saved.getReturnTrackingNumber());
        eventPublisher.publishEvent(new ReturnApprovedEvent(ReturnEventUtils.toEventDto(saved)));
        return returnRequestMapper.toResponseDto(saved);
    }

    /**
     * Not transactional: the settlement must lock the order as the very first statement of its own
     * transaction (see {@link ReturnSettlementTransactionalDelegate}), so only the order uuid is
     * read here, outside it.
     */
    @Override
    public ReturnRequestResponseDto inspect(final UUID returnUuid, final ReturnInspectionDecision decision, final String refusalReason) {
        final UUID orderUuid = returnRequestRepository.findOrderUuidByUuid(returnUuid).orElseThrow(() -> notFound(returnUuid));
        return returnSettlementDelegate.inspect(orderUuid, returnUuid, decision, refusalReason);
    }

    @Override
    @Transactional
    public ReturnRequestResponseDto reject(final UUID returnUuid, final String rejectionReason) {
        final ReturnRequestEntity returnRequest = findRequested(returnUuid, ReturnStatus.REJECTED);
        returnRequest.setStatus(ReturnStatus.REJECTED);
        returnRequest.setRejectedAt(LocalDateTime.now());
        returnRequest.setRejectionReason(rejectionReason.strip());
        final ReturnRequestEntity saved = returnRequestRepository.saveAndFlush(returnRequest);
        log.info("Return {} rejected", saved.getUuid());
        return returnRequestMapper.toResponseDto(saved);
    }

    /** The return, checked to be {@code REQUESTED}: the only status an admin decision applies to. */
    private ReturnRequestEntity findRequested(final UUID returnUuid, final ReturnStatus target) {
        final ReturnRequestEntity returnRequest = returnRequestRepository.findByUuid(returnUuid).orElseThrow(() -> notFound(returnUuid));
        if (returnRequest.getStatus() != ReturnStatus.REQUESTED) {
            throw new InvalidReturnStatusTransitionException(RETURN_PREFIX + returnUuid + " is " + returnRequest.getStatus()
                    + ": cannot become " + target + " (only a " + ReturnStatus.REQUESTED + " return can)");
        }
        return returnRequest;
    }

    private void markApproved(final ReturnRequestEntity returnRequest, final LocalDateTime now) {
        returnRequest.setStatus(ReturnStatus.APPROVED);
        returnRequest.setApprovedAt(now);
        returnRequest.setReturnTrackingNumber(shippingProviderStrategyFactory.getStrategy(returnRequest.getCarrier()).createReturnTrackingNumber());
    }

    private static ReturnRequestNotFoundException notFound(final UUID returnUuid) {
        return new ReturnRequestNotFoundException(RETURN_PREFIX + returnUuid + " not found");
    }
}
